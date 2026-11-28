# Phase 2 Implementation Plan — Player Service & API Gateway

## Objective
Implement the complete `player-service` (REST + gRPC + PostgreSQL 17 + Flyway + BCrypt + RS256 JWT) and `api-gateway` (Spring Cloud Gateway 5 WebFlux + RS256 verification + API-key auth + header stripping + friends authorization + Redis token-bucket rate limiting).

## Expected Deliverables
- `player-service/` module (ports `8081` HTTP, `9081` gRPC, database `player_db`):
  - Flyway migration `V1__init_player_schema.sql` (`players`, `friendships`, constraints, indexes).
  - BCrypt + RS256 JWT token issuance (15-minute expiry, claims `sub`, `region`, `roles`).
  - REST endpoints: register, login, `/me`, `/{id}`, friend request, friend accept, list accepted friends.
  - Complete `PlayerService` gRPC server (`GetPlayer`, `ValidatePlayers`, `GetFriendIds`).
  - RFC 9457 `ProblemDetail` centralized exception handler and HikariCP externalized config.
  - Unit tests (`*Test`) and PostgreSQL Testcontainers integration tests (`*IT`, including cross-database isolation test).
- `api-gateway/` module (port `8080`, reactive WebFlux, no virtual threads):
  - Spring Cloud Gateway 5 WebFlux routing (`spring.cloud.gateway.server.webflux.*`).
  - `GatewayAuthFilter`: strips untrusted `X-Player-*` headers, permits public endpoints, validates `X-Api-Key` for `POST /api/v1/matches/complete`, validates RS256 JWTs for protected routes, enforces `playerId == sub` (HTTP 403) on `/api/v1/leaderboards/{gameId}/friends/{playerId}`.
  - Redis-backed `RequestRateLimiter` keyed by authenticated player ID or client IP, plus `loadtest` profile.
  - Unit tests covering all security, header stripping, and authorization invariants.

## Files & Modules Affected
- Root `pom.xml` (register `player-service` and `api-gateway` modules).
- `player-service/**`
- `api-gateway/**`

## Architectural Decisions
- **Nimbus JOSE + JWT (`10.11`)**: Clean RS256 signing in `player-service` and signature/expiry verification in `api-gateway` using standard PKCS#8 private / X.509 public PEM files.
- **Bidirectional Accepted Friendships**: Friend requests store `(requester_id, friend_id, PENDING)`. Accepting flips status to `ACCEPTED`, and queries check both `(player_id = :id OR friend_id = :id) AND status = 'ACCEPTED'` so either player sees the accepted friendship.
- **Spring Boot 4.1 Spring gRPC**: Uses `spring-boot-starter-grpc-server` with `@GrpcService` / Spring bean registration and `spring.grpc.server.port=9081`.

## Security Implications
- Private key is never stored in Git; loaded from `${JWT_PRIVATE_KEY_PATH}` in `player-service` only (`api-gateway` loads only the public key).
- Constant-time comparison (`MessageDigest.isEqual`) prevents timing side-channels on `X-Api-Key`.
- Client-supplied `X-Player-Id` and `X-Player-Region` headers are unconditionally removed before setting trusted gateway headers.

## Tests & Acceptance Criteria
- `./mvnw -B clean verify` compiles all modules and passes all unit tests across `common-events`, `player-service`, and `api-gateway`.
- Real PostgreSQL Testcontainers tests compile cleanly and verify schema constraints, gRPC methods, and database user isolation when Docker is available.
