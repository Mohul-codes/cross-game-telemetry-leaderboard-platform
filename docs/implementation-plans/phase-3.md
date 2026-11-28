# Phase 3 Implementation Plan — Match Service & Transactional Outbox

## Objective
Implement `match-service` (port `8082`, database `match_db`) with strict input validation, 1-second deadline gRPC player validation against `player-service`, idempotent match ingestion handling concurrent unique-constraint races, and a transactional outbox publisher preserving W3C `traceparent` headers.

## Expected Deliverables
- `match-service/` Maven module (`pom.xml`, `application.yml`, Flyway `V1__init_match_schema.sql`).
- `POST /api/v1/matches/complete` returning HTTP 201 on first creation, HTTP 200 on duplicate `externalMatchId`, HTTP 422 with `missingPlayerIds` for unknown players, and HTTP 503 with `Retry-After` if `player-service` gRPC is unavailable.
- Atomic PostgreSQL persistence of `matches`, `match_participants`, and `match_outbox` in one transaction (zero dual-writes).
- `OutboxPublisher` polling every 200 ms using `FOR UPDATE SKIP LOCKED LIMIT 100`, publishing with `acks=all` + idempotent Kafka producer, waiting for broker ack before updating `published_at`, and restoring W3C `traceparent`.
- Metric `telemetry.matches.ingested` tagged by `gameId`.
- Unit tests (`MatchIngestionServiceTest`, `OutboxPublisherTest`) and real PostgreSQL + Kafka Testcontainers integration tests (`MatchOutboxRecoveryIT` demonstrating **Scenario C — Outbox publisher crash**).

## Files & Modules Affected
- Root `pom.xml` (register `match-service`).
- `match-service/**`

## Database & Messaging Changes
- `match_db` tables: `matches`, `match_participants`, `match_outbox`.
- Partial index `idx_match_outbox_unpublished` on `match_outbox (id) WHERE published_at IS NULL`.
- Publishes JSON `MatchCompletedEvent` to `match.completed.v1` keyed by `matchId` with `event-id`, `schema-version`, and `traceparent` headers.

## Security Implications
- Game-server API key authentication is enforced at `api-gateway`; `match-service` validates all business fields, player existence via gRPC, and rejects malformed inputs with RFC 9457 responses.

## Tests & Acceptance Criteria
- Unit tests verify validation, duplicate player rejection, 422/503 gRPC error mapping, 201 vs 200 idempotency, and outbox `traceparent` propagation.
- `MatchOutboxRecoveryIT` verifies atomic outbox persistence, publisher crash before `published_at` commit, republishing with identical deterministic `eventId`, and consumer deduplication readiness.
