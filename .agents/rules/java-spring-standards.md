---
trigger: always_on
description: Java 21, Spring Boot 4.1, Jackson 3, Flyway, and security standards for all services.
---

# Java 21 & Spring Boot 4.1 Standards

1. **Java 21 Idioms**:
   - All REST request/response DTOs and Kafka payloads must be Java `record` types.
   - Use constructor-based dependency injection exclusively; never use field `@Autowired`.
   - Organize source packages by feature (`auth`, `player`, `match`, `outbox`, `stats`, `leaderboard`, `achievement`, `grpc`, `config`, `error`).
2. **Spring Boot 4.1 & Jackson 3**:
   - Import Jackson 3 types from `tools.jackson.databind.*` and `tools.jackson.core.*`.
   - Use Spring Boot 4 modular starters (`spring-boot-starter-webmvc`, `spring-boot-starter-flyway`, `spring-boot-starter-opentelemetry`, `spring-boot-starter-grpc-server`, `spring-boot-starter-grpc-client`).
   - Enable `spring.threads.virtual.enabled=true` on all servlet (MVC) services; do not enable on `api-gateway` (WebFlux).
3. **Error Handling & Validation**:
   - Validate all external inputs with Jakarta Validation (`@Valid`, `@NotBlank`, `@NotNull`, `@Min`, `@Max`, `@Size`).
   - Return RFC 9457 `ProblemDetail` (`application/problem+json`) from centralized exception handlers.
   - Never expose stack traces, SQL errors, or secret values in HTTP responses or logs.
4. **Persistence**:
   - All schema changes live in Flyway migrations (`src/main/resources/db/migration/V{n}__{description}.sql`).
   - Always set `spring.jpa.hibernate.ddl-auto=validate`.
   - Configure HikariCP bounds explicitly from environment variables so aggregate pools fit within PostgreSQL `max_connections`.
5. **Security**:
   - Passwords hashed with BCrypt.
   - Player JWTs signed with RS256, 15-minute expiry, private key loaded from external filesystem/env and excluded from Git.
   - Gateway strips untrusted client `X-Player-Id` / `X-Player-Region` headers before propagating verified identity.
