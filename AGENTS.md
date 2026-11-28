# AGENTS.md — Engineering Constitution

This repository implements the **Cross-Game Player Telemetry & Leaderboard Platform** as a Java 21 / Spring Boot 4.1.3 distributed microservices monorepo.

## Core Architecture & Service Boundaries
1. **Six Microservices**: `api-gateway` (8080), `player-service` (8081 / gRPC 9081), `match-service` (8082), `statistics-service` (8083), `leaderboard-service` (8084 / gRPC 9084), `achievement-service` (8085).
2. **Two Shared Libraries**: `common-proto` (frozen gRPC contracts) and `common-events` (frozen Java 21 Kafka event records).
3. **Strict Database Isolation**: Every JDBC service owns an isolated PostgreSQL 17 database (`player_db`, `match_db`, `stats_db`, `achievement_db`) with a dedicated least-privilege database role. Cross-service database reads/writes are forbidden.
4. **Communication Model**:
   - Synchronous inter-service calls use gRPC (`com.telemetry.proto.v1`) with strict deadlines (1000 ms for `ValidatePlayers`, 500 ms for `GetFriendIds`).
   - Asynchronous match fan-out uses Apache Kafka 4.x (`match.completed.v1`, 6 partitions, JSON payloads, transactional outbox).

## Mandatory Coding Invariants
- **Java 21**: Use records for all REST DTOs and Kafka event payloads. Constructor injection only. Package-by-feature organization.
- **Spring Boot 4.1 / Jackson 3**: Use `tools.jackson.*` packages (never `com.fasterxml.jackson.*` for application code). Use Spring Cloud Gateway 5 WebFlux (`spring-cloud-starter-gateway-server-webflux`, `spring.cloud.gateway.server.webflux.*`).
- **Virtual Threads**: Enabled (`spring.threads.virtual.enabled=true`) on all five Spring MVC services; disabled on reactive `api-gateway`.
- **Database Migrations**: Flyway only (`V{n}__{description}.sql`) with `spring.jpa.hibernate.ddl-auto=validate`.
- **Errors & Validation**: Jakarta Validation on all inputs; centralized `@RestControllerAdvice` returning RFC 9457 `application/problem+json`.
- **Logging**: Structured SLF4J logging with trace/span IDs. Zero `System.out` / `System.err`.
- **Reliability**: Transactional outbox (`FOR UPDATE SKIP LOCKED`), at-least-once Kafka delivery + idempotent consumers (`processed_events` / Redis Lua `SET NX EX`), `@RetryableTopic` (1 initial + 3 retries at 1s/2s/4s, DLT `.dlt`).

## Rules & Skills
- `.agents/rules/java-spring-standards.md`
- `.agents/rules/testing-observability.md`
- `.agents/skills/spring-boot-4-standards/SKILL.md`
