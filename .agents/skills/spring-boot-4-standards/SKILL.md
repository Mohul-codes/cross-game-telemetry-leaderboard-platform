---
name: spring-boot-4-standards
description: Domain conventions for Spring Boot 4.1.3, Spring Cloud Gateway 5, Spring gRPC 1.1, and Jackson 3 in this monorepo.
---

# Spring Boot 4.1.3 Monorepo Patterns

- **Jackson 3**: Always use `tools.jackson.databind.ObjectMapper` and `tools.jackson.databind.json.JsonMapper`.
- **Spring Cloud Gateway 5 WebFlux**: Use `spring-cloud-starter-gateway-server-webflux` and configure routes under `spring.cloud.gateway.server.webflux.routes`.
- **Spring gRPC 1.1**: Use `spring-boot-starter-grpc-server` / `spring-boot-starter-grpc-client` managed by Spring Boot 4.1.3.
- **Layered Containers**: Extract layers via `java -Djarmode=tools -jar app.jar extract --layers --launcher` (no legacy `layertools`).
- **Telemetry Metrics**:
  - `telemetry.matches.ingested` (tag: `gameId`)
  - `telemetry.kafka.duplicates.skipped` (tag: `service`)
  - `leaderboard.query.latency` (tag: `boardType`, histogram/SLO enabled)
  - `achievements.unlocked` (tag: `code`)
