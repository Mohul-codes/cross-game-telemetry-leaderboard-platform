# Phase 0 Implementation Plan — Repository Foundation & Frozen Contracts

## Objective
Establish the multi-module Maven monorepo foundation for the Cross-Game Player Telemetry & Leaderboard Platform on Java 21 LTS, Spring Boot 4.1.3, Spring Cloud 2025.1.5, Spring gRPC 1.1.2, and Jackson 3 (`tools.jackson`), along with frozen Protocol Buffers contracts (`common-proto`) and shared Kafka event records (`common-events`).

## Expected Deliverables
- Initialized Git repository at `telemetry-leaderboard-platform/` with conventional commit history.
- Parent Maven POM (`pom.xml`) with pinned stable versions and Maven Wrapper (`mvnw`, `.mvn/`).
- Engineering standards (`AGENTS.md`, `.agents/rules/java-spring-standards.md`, `.agents/rules/testing-observability.md`, `.agents/skills/`).
- Frozen gRPC contracts in `common-proto` (`player.proto`, `leaderboard.proto`) with generated Java/gRPC stubs.
- Shared Kafka event contracts in `common-events` (`MatchCompletedEvent`, `PlayerMatchResult`, `EventIdGenerator`, `Region`, `TelemetryTopics`, `TelemetryHeaders`) with Jackson 3 serialization and deterministic UUID v5 `eventId` generation.
- Repository governance files (`.gitignore`, `.env.example`, `LICENSE`, `CONTRIBUTING.md`, `SECURITY.md`, `docs/DEVIATIONS.md`).

## Files & Modules Affected
- `pom.xml`, `mvnw`, `.mvn/wrapper/maven-wrapper.properties`
- `AGENTS.md`, `.agents/rules/*.md`, `.agents/skills/spring-boot-4-standards/SKILL.md`
- `common-proto/pom.xml`, `common-proto/src/main/proto/player.proto`, `common-proto/src/main/proto/leaderboard.proto`
- `common-events/pom.xml`, `common-events/src/main/java/com/telemetry/events/**`, `common-events/src/test/java/com/telemetry/events/**`
- `.gitignore`, `.env.example`, `LICENSE`, `CONTRIBUTING.md`, `SECURITY.md`, `docs/DEVIATIONS.md`

## Architectural Decisions
- **Spring Boot 4.1.3**: Latest GA 4.1.x patch (resolved from Maven Central); provides Spring Framework 7, Spring Security 7, Spring Kafka 4.1.3, Jackson 3.1.8 (`tools.jackson`), Flyway 12.4.0, OpenTelemetry 1.62.0, and first-class Spring gRPC 1.1.2 (`spring-boot-starter-grpc-server` / `spring-boot-starter-grpc-client`).
- **Spring Cloud 2025.1.5**: Latest 2025.1.x GA patch providing Spring Cloud Gateway 5 (`spring-cloud-starter-gateway-server-webflux` 5.0.5). Compatibility with Spring Boot 4.1.3 will be verified directly in Phase 2 integration tests.
- **Protobuf Codegen**: Uses `io.github.ascopes:protobuf-maven-plugin:5.1.12` (managed by Spring Boot 4.1.3) with `com.google.protobuf:protobuf-java:4.36.2` and `io.grpc:grpc-java:1.84.1`.
- **Deterministic Event IDs**: `EventIdGenerator.forMatchCompleted(UUID matchId)` computes a deterministic RFC 4122 name-based UUID (v3/v5 via SHA-1 namespace hashing) so outbox republishes always yield the exact same `eventId`.

## Database & Messaging Changes
- Defines topic constant `match.completed.v1` and DLT suffix `.dlt` (`match.completed.v1.dlt`).
- Defines JSON event schema version `"1"` without Avro or Schema Registry.
- No database migrations in Phase 0 (owned per service starting in Phase 2).

## Security Implications
- `.gitignore` excludes RSA private keys (`*.pem`, `infra/keys/jwt-private.pem`), `.env`, Terraform state (`*.tfstate*`), and local secrets.
- `.env.example` provides documented non-secret placeholders only.

## Tests & Acceptance Criteria
- `./mvnw -q clean install` compiles `common-proto` and `common-events` cleanly.
- Generated Protobuf/gRPC classes exist in `common-proto/target/generated-sources/protobuf/` for `com.telemetry.proto.v1.PlayerServiceGrpc` and `com.telemetry.proto.v1.LeaderboardServiceGrpc`.
- Unit tests in `common-events` verify deterministic `eventId`, Jackson 3 serialization/deserialization, and Jakarta Validation constraints.
