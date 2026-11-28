---
trigger: always_on
description: Testing, Kafka reliability, observability, and zero-fabrication rules.
---

# Testing, Reliability & Observability Standards

1. **Testing Strategy**:
   - Unit tests (`*Test.java`) use JUnit 5, Mockito, and AssertJ.
   - Integration tests (`*IT.java`) use real Testcontainers (PostgreSQL 17, Apache Kafka 4, Redis 7) and Awaitility. Never substitute H2 or embedded Kafka for real integration tests.
   - Never weaken, delete, or skip assertions to achieve a green build.
2. **Kafka Consumer & Outbox Reliability**:
   - Producers enable idempotence (`acks=all`, `enable.idempotence=true`) and key `match.completed.v1` by `matchId`.
   - Consumers use `ErrorHandlingDeserializer`, deduplicate by deterministic `eventId`, and configure `@RetryableTopic` with 4 total attempts (1 initial + 3 retries, 1s/2s/4s exponential backoff) and `dltTopicSuffix = ".dlt"`.
   - Deserialization and validation exceptions bypass retries and route directly to the DLT (`match.completed.v1.dlt`).
3. **Observability**:
   - Expose `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, and `/actuator/prometheus`.
   - Export OTLP traces to `${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4317}` with 100% sampling in dev.
   - Propagate W3C `traceparent` across HTTP, gRPC, transactional outbox JSON headers, and Kafka headers.
   - Include `traceId` and `spanId` in all log lines. Zero `System.out` / `System.err`.
4. **Honesty**:
   - Never fabricate test outputs, coverage percentages, trace IDs, screenshots, or benchmark numbers.
