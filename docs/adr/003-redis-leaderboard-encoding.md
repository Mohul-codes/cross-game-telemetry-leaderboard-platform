# ADR 003: Redis 53-Bit Composite Leaderboard Score & Replay Recovery

- **Status**: Accepted
- **Date**: 2026-11-28
- **Decision Makers**: Platform Architecture

## Context

Redis Sorted Sets (`ZSET`) provide `O(log N)` rank updates (`ZADD`), `O(log N)` rank lookup (`ZREVRANK`), and `O(log N + M)` top-N/neighbour queries (`ZREVRANGE`). However, Redis stores ZSET scores as IEEE-754 64-bit double-precision floats, which represent integers **without any rounding loss only up to `2^53 - 1` (`9,007,199,254,740,991`)**.

Additionally, two requirements must be satisfied simultaneously:
1. **Deterministic tie-breaking**: When two players hold the exact same score (`points`), the player who reached that score **earlier** must rank strictly higher.
2. **Exact integer arithmetic**: Encoding points and tie-break timestamp into a floating-point decimal fraction (e.g., `points + (1 / timestamp)`) loses precision as points grow and produces nondeterministic rank flips.
3. **Volatile store recoverability**: Redis is an in-memory projection store; if Redis loses data (AOF corruption, flush, or region migration), leaderboards must be rebuildable without storing a duplicate SQL leaderboard table.

## Decision

### 1. Exact 53-Bit Integer Composite Score Formula

We allocate the 53 exact integer bits of IEEE-754 `double` into two non-overlapping bit fields:

- **Lower 27 bits (`0 .. 134,217,727`)**: Inverted elapsed seconds since `EPOCH_2026 = 2026-01-01T00:00:00Z`:
  ```text
  MAX_TIME_OFFSET = 2^27 - 1 = 134,217,727 (~4.25 years: 2026-01-01 to 2030-04-03)
  invertedTime    = MAX_TIME_OFFSET - clamp(secondsSinceEpoch2026, 0, MAX_TIME_OFFSET)
  ```
- **Upper 26 bits (`0 .. 67,108,863`)**: Cumulative integer leaderboard points (`points`).
- **Composite Score**:
  ```text
  compositeScore = points * 2^27 + invertedTime
  ```

Properties:
- Maximum value: `67,108,863 * 134,217,728 + 134,217,727 = 9,007,199,254,740,991 = 2^53 - 1`.
- Every representable composite score converts to `double` and back to `long` with **zero precision loss**.
- Higher `points` always wins; for identical `points`, an earlier timestamp yields a smaller `secondsSinceEpoch2026`, hence a larger `invertedTime`, hence a strictly higher `compositeScore` in `ZREVRANGE` / `ZREVRANK`.
- Decoding is exact:
  ```text
  points       = compositeScore >>> 27   (or floor(compositeScore / 2^27))
  invertedTime = compositeScore & ((1L << 27) - 1)
  ```

### 2. Atomic Lua Update Script (`update_leaderboard.lua`)

Because `ZINCRBY` cannot preserve the inverted-timestamp tie-breaker inside a single integer increment, `update_leaderboard.lua` atomically:
1. Acquires `processed:lb:{eventId}` via `SET ... NX EX 604800`.
2. For each player and each affected ZSET (`lb:{gameId}:global`, `lb:{gameId}:region:{region}`, `lb:{gameId}:season:{season}`):
   - Reads existing score with `ZSCORE`.
   - Extracts existing points via `math.floor(existing / 134217728)`.
   - Computes `newPoints = existingPoints + deltaPoints` (clamped to `[0, 67108863]`).
   - Writes `newComposite = newPoints * 134217728 + invertedTime` with `ZADD`.

### 3. Friends Leaderboard Without `ZINTERSTORE`

To avoid `O(N*K)` blocking writes on Redis during read requests:
- `leaderboard-service` calls `PlayerService.GetFriendIds` via gRPC (500 ms deadline, `ACCEPTED` friends only).
- Fetches scores in one `O(F)` round trip via `ZMSCORE lb:{gameId}:global {playerId} {friendIds...}`.
- Sorts the small friend list in memory by composite score descending.

### 4. Redis Disaster Recovery via Kafka Replay

Redis AOF (`appendonly yes`, `appendfsync everysec`) protects against clean restarts, while Kafka serves as the durable event log for full rebuilds:

1. **Retention Requirement**: Retain `match.completed.v1` in Kafka for at least the active season duration (or enable compacted/tiered storage or archival replay from `match_db` when events exceed broker retention).
2. **Full Rebuild Runbook**:
   - Pause `leaderboard-service` instances (`kubectl scale deploy/leaderboard-service --replicas=0`).
   - Flush stale leaderboard and dedup keys (`lb:*`, `processed:lb:*`) on the fresh/recovered Redis instance.
   - Reset consumer group offsets to earliest:
     ```bash
     kafka-consumer-groups.sh --bootstrap-server kafka:9092 \
       --group leaderboard-group \
       --topic match.completed.v1 \
       --reset-offsets --to-earliest --execute
     ```
   - Restart `leaderboard-service` instances; consumers deterministically recompute exact scores and tie-breakers using each event's original `completedAt` timestamp.
   - If the season spans longer than Kafka broker retention, replay historical match records from `match_db.matches` + `match_db.match_player_results` through a dedicated backfill job emitting the same deterministic `MatchCompletedEvent` records (same UUID v5 `eventId`).

## Alternatives Considered

- **PostgreSQL `ORDER BY score DESC` with materialized views**: Cannot sustain sub-10 ms p99 rank-and-neighbour queries under high write concurrency without heavy locking or stale caches.
- **Redis `ZINCRBY` without tie-breaking**: Tied players sort lexicographically by UUID string rather than achievement time.
- **Floating-point decimal tie-breaker (`score + 1e-10 * invertedTime`)**: Loses precision as integer score increases, causing silent tie-break corruption.

## Consequences

### Positive
- Exact, lossless integer ordering with sub-millisecond Redis reads.
- Single atomic Lua round-trip per match event covering deduplication and all three ZSET scopes.
- No blocking `ZINTERSTORE` calls on the read path.

### Negative
- The 27-bit epoch window covers ~4.25 years (`2026-01-01` to `2030-04-03`); before 2030, a new season epoch constant must be rolled out on a seasonal leaderboard boundary.
- Points are capped at `67,108,863` per player per leaderboard key.
