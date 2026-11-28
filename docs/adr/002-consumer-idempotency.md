# ADR 002: Consumer Idempotency & Deterministic Event Identifiers

- **Status**: Accepted
- **Date**: 2026-11-28
- **Decision Makers**: Platform Architecture

## Context

Because the platform uses a transactional outbox (ADR 004) with Kafka `acks=all` producers and non-blocking consumer retries (ADR 005), message delivery is **at-least-once**, not exactly-once. Duplicates can occur when:
1. The outbox publisher succeeds in writing to Kafka, then crashes before marking `published_at` in `match_db.outbox_events`.
2. A consumer processes a record, crashes before committing its Kafka offset, and receives the same record again after rebalance.
3. Operators replay messages from Kafka or a Dead Letter Topic (`.dlt`) during incident recovery or Redis reconstruction.

Without idempotency, re-delivered `MatchCompletedEvent` messages would double-count kills, wins, leaderboard points, and achievement progress.

## Decision

We combine **deterministic UUID v5 event identifiers** with **atomic store-native deduplication** in every consumer:

1. **Deterministic `eventId` (`EventIdGenerator`)**:
   - `eventId` is derived deterministically via RFC 4122 UUID v5 from `(matchId, schemaVersion)` using a fixed namespace UUID (`TelemetryConstants.EVENT_ID_NAMESPACE`).
   - Re-generating or re-publishing an event for the same match produces the identical `eventId`.
2. **PostgreSQL Consumers (`statistics-service`, `achievement-service`)**:
   - Each database maintains a dedicated `processed_events(event_id UUID PRIMARY KEY, processed_at TIMESTAMPTZ NOT NULL)` table.
   - Inside the same `@Transactional` boundary as the domain update, the consumer executes:
     ```sql
     INSERT INTO processed_events (event_id, processed_at)
     VALUES (:eventId, NOW())
     ON CONFLICT (event_id) DO NOTHING
     ```
   - If `rowsAffected == 0`, the event was already processed and the consumer returns immediately without mutating stats or achievements.
   - If `rowsAffected == 1`, domain mutations run inside the same transaction; if any failure occurs, the entire transaction rolls back—including the `processed_events` insert—allowing safe retry.
3. **Redis Consumer (`leaderboard-service`)**:
   - Executes a single atomic Redis Lua script (`update_leaderboard.lua`) that first evaluates:
     ```lua
     local acquired = redis.call('SET', KEYS[1], '1', 'NX', 'EX', ARGV[1])
     if not acquired then return 0 end
     ```
   - `KEYS[1]` is `processed:lb:{eventId}` with a 7-day TTL (`604800` seconds).
   - Because Redis executes Lua scripts atomically on a single thread, deduplication and all `ZADD` updates (global, regional, seasonal) either happen together once or are skipped completely.

## Alternatives Considered

- **Kafka Transactions / `read_committed` Exactly-Once Semantics (EOS)**: Only covers Kafka-to-Kafka pipelines; cannot span external PostgreSQL or Redis writes atomically without distributed two-phase commit (XA), which Redis does not support.
- **Application-level check-then-insert (`SELECT` followed by `INSERT`)**: Vulnerable to TOCTOU race conditions under concurrent redelivery or rebalance overlap.
- **In-memory LRU deduplication cache**: Lost on restart and not shared across multiple replicas of a consumer service.

## Consequences

### Positive
- Zero double-counting across restarts, rebalances, outbox redeliveries, and DLT replays.
- Lock-free fast path via primary-key `ON CONFLICT DO NOTHING` in Postgres and single-round-trip Lua execution in Redis.
- No distributed 2PC overhead.

### Negative
- `processed_events` tables grow linearly with ingested matches and require periodic retention pruning (e.g., archiving rows older than Kafka topic retention).
- Redis deduplication keys expire after 7 days; replaying events older than 7 days requires clearing or rebuilding leaderboard keys first (see ADR 003).
