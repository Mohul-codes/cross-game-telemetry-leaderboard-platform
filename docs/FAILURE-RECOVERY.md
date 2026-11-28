# Failure Recovery & Distributed Reliability Guide

This document defines the delivery guarantees, failure modes, automated recovery mechanisms, and verification scenarios implemented across the Cross-Game Player Telemetry & Leaderboard Platform.

---

## 1. Delivery Semantics (Honest Disclosure)

The platform intentionally implements **At-Least-Once Delivery + Idempotent Consumers** rather than claiming distributed exactly-once semantics:

| Stage | Guarantee | Mechanism |
|---|---|---|
| Client -> `match-service` | Idempotent ingestion | Unique constraint on `matches(external_match_id)` returning `201 Created` on first write and `200 OK` on replay (including concurrent race recovery on `DataIntegrityViolationException`). |
| `match-service` -> `match_db` | ACID Atomic | Single PostgreSQL transaction writes `matches`, `match_player_results`, and `outbox_events`. |
| `match_db` -> Kafka (`match.completed.v1`) | At-Least-Once | `OutboxPublisher` polls every `200 ms` with `FOR UPDATE SKIP LOCKED`, sends via idempotent Kafka producer (`acks=all`, `enable.idempotence=true`), and sets `published_at` only after broker acknowledgement. |
| Kafka -> `statistics-service` / `achievement-service` | Effectively-Once State Update | Atomic `INSERT INTO processed_events(event_id) VALUES (...) ON CONFLICT DO NOTHING` in the same `@Transactional` boundary as domain updates. |
| Kafka -> `leaderboard-service` | Effectively-Once State Update | Single atomic Redis Lua script (`update_leaderboard.lua`) executing `SET processed:lb:{eventId} 1 NX EX 604800` + all `ZADD` mutations. |

---

## 2. Synchronous Dependency Failure Modes

### 2.1 `player-service` Unavailable During Match Ingestion
- `match-service` invokes `PlayerService.ValidatePlayers` over gRPC with a **1,000 ms deadline**.
- **Missing player IDs**: Returns HTTP `422 Unprocessable Content` (RFC 9457 `ProblemDetail`) listing every missing `playerId` and writes nothing to `match_db`.
- **`player-service` down / deadline exceeded**: Fails fast with HTTP `503 Service Unavailable` and header `Retry-After: 5`. Game servers safely retry using the same `externalMatchId`.

### 2.2 `player-service` Unavailable During Friends Leaderboard Query
- `leaderboard-service` invokes `PlayerService.GetFriendIds` over gRPC with a **500 ms deadline**.
- If `player-service` times out or is unreachable, `leaderboard-service` fails fast with HTTP `503 Service Unavailable` rather than blocking Netty/Tomcat threads or returning stale/unauthorized friend lists.

### 2.3 Gateway Ownership & Header Spoofing Protection
- `api-gateway` strips all client-supplied `X-Player-*` headers before verifying RS256 JWT signatures.
- Requests to `/api/v1/leaderboards/{gameId}/friends/{playerId}` where `{playerId}` does not match the JWT `sub` claim are rejected immediately at the edge with HTTP `403 Forbidden`.

---

## 3. Automated Recovery Scenarios (Scenarios A–D)

Each core failure scenario is codified as a real Testcontainers integration test (`*IT.java` with PostgreSQL 17, Redis 7, and Kafka 4 — zero mocked brokers or databases):

### Scenario A — Transient Consumer Failure & Automatic Retry Recovery
- **Failure**: A consumer experiences transient failures (e.g., temporary DB hiccup) on the first 2 delivery attempts.
- **Mechanism**: Spring Kafka `@RetryableTopic(attempts = "4", backoff = @Backoff(delay = 1000, multiplier = 2.0))` routes the failed record through `match.completed.v1-retry-0` (1s) -> `match.completed.v1-retry-1` (2s) -> `match.completed.v1-retry-2` (4s) without blocking healthy messages in the primary partition.
- **Verification**: `StatisticsReliabilityIT#scenarioA_transientFailureRecoversViaRetryTopics` proves the event succeeds automatically on attempt 3 with accurate stats and zero DLT entries.

### Scenario B — Duplicate Event Redelivery (Idempotency)
- **Failure**: The exact same `MatchCompletedEvent` (same deterministic UUID v5 `eventId`) is published multiple times (simulating outbox crash-before-mark or consumer rebalance replay).
- **Mechanism**:
  - Postgres consumers execute `INSERT INTO processed_events ... ON CONFLICT DO NOTHING`; duplicate deliveries return `0` rows affected and exit cleanly.
  - Redis consumer's Lua script evaluates `SET processed:lb:{eventId} 1 NX EX 604800`; duplicate deliveries return `0` and skip all `ZADD` commands.
- **Verification**: `StatisticsReliabilityIT#scenarioB_duplicateEventDoesNotDoubleCount`, `LeaderboardServiceIT` (duplicate event test), and `AchievementServiceIT` (duplicate event test).

### Scenario C — Kafka Outage During Match Ingestion (Transactional Outbox Recovery)
- **Failure**: Kafka broker is unreachable or publishing fails while game servers continue submitting matches.
- **Mechanism**:
  - `POST /api/v1/matches/complete` still commits `matches`, `match_player_results`, and `outbox_events(published_at = NULL)` atomically and responds `201 Created`.
  - `OutboxPublisher` leaves `published_at = NULL` on publish failure and retries every `200 ms`.
  - Once Kafka recovers, all queued outbox rows are published in `created_at` order with their original W3C `traceparent` header restored, and `published_at` is stamped.
- **Verification**: `MatchOutboxRecoveryIT#scenarioC_outboxRecoversAfterTransientKafkaPublishFailure` uses `OutboxPublishHook` to fail initial broker sends, verifies `published_at IS NULL`, clears the fault, and proves automatic delivery to real Kafka `match.completed.v1` with `published_at IS NOT NULL`.

### Scenario D — Poison Message Isolation to Dead Letter Topic
- **Failure**: A corrupt JSON payload or invalid schema record lands on `match.completed.v1`.
- **Mechanism**: Non-retryable exceptions (`DeserializationException`, `MessageConversionException`, `IllegalArgumentException`) bypass retry topics immediately and route to `match.completed.v1.dlt`. Healthy subsequent events on the same partition continue processing unimpeded.
- **Verification**: `StatisticsReliabilityIT#scenarioD_poisonMessageRoutesToDltWithoutBlockingHealthyEvents`.

---

## 4. Operational Recovery Runbooks

### 4.1 Replaying Dead Letter Topic (`match.completed.v1.dlt`)
1. Inspect failed messages and exception headers (`kafka_dlt-exception-message`, `kafka_dlt-original-topic`, `traceparent`) via Kafka UI (`http://localhost:8090`) or `kafka-console-consumer.sh`.
2. Deploy the consumer bug fix (or transform/discard permanently invalid test payloads).
3. Replay valid records back to `match.completed.v1`; consumer idempotency (`processed_events` / `processed:lb:{eventId}`) guarantees already-processed events are safely ignored.

### 4.2 Full Redis Leaderboard Rebuild from Kafka
See [ADR 003](adr/003-redis-leaderboard-encoding.md#4-redis-disaster-recovery-via-kafka-replay) for the step-by-step offset reset and `match_db` backfill procedure.

### 4.3 Outbox Backlog & Lag Diagnostics
- Query unpublished outbox count on `match_db`:
  ```sql
  SELECT COUNT(*), MIN(created_at) FROM outbox_events WHERE published_at IS NULL;
  ```
- Inspect Grafana dashboard **Cross-Game Telemetry Platform — Overview** (`Kafka Consumer Lag` and `Matches Ingested / sec` panels).
- Correlate slow or failed events end-to-end in Grafana Tempo using the `traceparent` stored in `outbox_events` and Kafka message headers.
