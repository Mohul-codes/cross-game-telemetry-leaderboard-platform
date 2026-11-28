# ADR 004: Transactional Outbox Pattern for Match Event Publishing

- **Status**: Accepted
- **Date**: 2026-11-28
- **Decision Makers**: Platform Architecture

## Context

When `match-service` ingests a completed match (`POST /api/v1/matches/complete`), two state transitions must occur reliably:
1. Persist the match and player results in `match_db` (PostgreSQL).
2. Publish `MatchCompletedEvent` to Kafka topic `match.completed.v1`.

Writing to PostgreSQL and then calling `KafkaTemplate.send()` directly inside the HTTP handler creates the **dual-write problem**:
- If the database commits and Kafka is momentarily unreachable (or the JVM crashes before producing), the match exists in `match_db` forever while `statistics-service`, `leaderboard-service`, and `achievement-service` never receive the event.
- Conversely, if Kafka succeeds first and the database transaction rolls back (e.g., unique constraint violation on `external_match_id`), downstream consumers process phantom matches that were never committed.

## Decision

We implement the **Transactional Outbox Pattern** inside `match-service`:

1. **Single ACID Transaction (`MatchPersistenceService`)**:
   - Inserts into `matches`, `match_player_results`, and `outbox_events` inside one PostgreSQL transaction.
   - `outbox_events` stores `event_id` (deterministic UUID v5), `aggregate_id` (`match_id`), `topic` (`match.completed.v1`), `partition_key` (`game_id`), `payload` (JSONB), `traceparent` (captured W3C trace context from the incoming HTTP request), `created_at`, and `published_at` (`NULL` until published).
   - A partial index (`CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE published_at IS NULL`) keeps polling fast even as historical rows accumulate.
2. **Concurrent-Safe Polling Publisher (`OutboxPublisher`)**:
   - Polls every `200 ms` (`batchSize = 50`) using:
     ```sql
     SELECT * FROM outbox_events
     WHERE published_at IS NULL
     ORDER BY created_at ASC
     LIMIT :batchSize
     FOR UPDATE SKIP LOCKED
     ```
   - `FOR UPDATE SKIP LOCKED` enables multiple horizontal replicas of `match-service` (e.g., scaled via Kubernetes HPA) to drain distinct outbox batches concurrently without duplicate work or lock contention.
   - Publishes synchronously (`send(...).get(5, SECONDS)`) using an idempotent Kafka producer (`enable.idempotence=true`, `acks=all`) and injects the stored `traceparent` header so downstream consumer spans link seamlessly to the originating HTTP ingestion trace in Grafana Tempo.
   - Marks `published_at = NOW()` only after Kafka broker acknowledgement succeeds.
   - If Kafka is down, the transaction leaves `published_at = NULL` and retries automatically on the next 200 ms cycle once Kafka recovers.

## Alternatives Considered

- **Direct `KafkaTemplate.send()` after DB commit**: Vulnerable to permanent data loss on broker outage or JVM crash between DB commit and Kafka ack.
- **Debezium Change Data Capture (CDC) via Kafka Connect**: Excellent at high scale, but requires Kafka Connect + Debezium connectors + PostgreSQL logical replication slots (`wal_level=logical`), adding ~1–1.5 GiB RAM overhead and operational complexity that violates the 16 GB laptop budget.
- **XA / Two-Phase Commit**: Not supported by Apache Kafka and degrades ingestion throughput.

## Consequences

### Positive
- Zero lost match events during Kafka broker outages or pod crashes (verified by `MatchOutboxRecoveryIT`, Scenario C).
- Ingestion latency is decoupled from Kafka broker hiccups; game servers receive `201 Created` immediately after PostgreSQL commits.
- End-to-end W3C trace continuity across the asynchronous DB -> Kafka boundary.
- Horizontal scaling of `match-service` is safe via `FOR UPDATE SKIP LOCKED`.

### Negative
- Introduces ~0–200 ms average polling latency before events appear in Kafka.
- Guarantees **at-least-once** delivery (if the publisher crashes after Kafka ack but before updating `published_at`), making downstream consumer idempotency (ADR 002) mandatory.
- Requires periodic cleanup/archival of published `outbox_events` rows older than retention policy.
