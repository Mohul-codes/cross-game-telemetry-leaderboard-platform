# Phase 5 Implementation Plan — Observability Acceptance

## Objective
Verify end-to-end observability across all six microservices, Apache Kafka 4.4, gRPC calls, transactional outbox trace context propagation, Prometheus scraping, OpenTelemetry Collector, Grafana Tempo, and provisioned Grafana dashboards.

## Expected Deliverables
- End-to-end W3C `traceparent` propagation verified across:
  `api-gateway -> match-service -> player-service (gRPC) -> match_outbox -> Kafka (match.completed.v1) -> statistics-service / leaderboard-service / achievement-service`.
- Structured log correlation (`[%X{traceId:-},%X{spanId:-}]`) verified across all six `application.yml` configurations.
- Custom Micrometer metrics verified across services:
  - `telemetry.matches.ingested` (tag: `gameId`)
  - `telemetry.kafka.duplicates.skipped` (tag: `service`)
  - `telemetry.kafka.dlt.messages` (tag: `service`)
  - `leaderboard.query.latency` (tag: `boardType`, Prometheus histogram + p50/p95/p99)
  - `achievements.unlocked` (tag: `code`)
- `docs/images/README.md` documenting capture procedure and explicit TODO placeholders for `trace-waterfall.png` and `grafana-overview.png` where live Docker execution is blocked.

## Files & Modules Affected
- `docs/implementation-plans/phase-5.md`
- `docs/images/README.md`
- Static verification across all 6 `application.yml` files, `infra/prometheus/prometheus.yml`, `infra/otel/otel-collector-config.yaml`, `infra/tempo/tempo.yaml`, and `infra/grafana/provisioning/**`.

## Tests & Acceptance Criteria
- Unit test `OutboxPublisherTest` verifies W3C `traceparent` header extraction and restoration onto Kafka `ProducerRecord`.
- Live cross-service trace screenshot in Grafana Explore -> Tempo is marked BLOCKED in this Dockerless gVisor environment (zero fabricated trace IDs or screenshots).
