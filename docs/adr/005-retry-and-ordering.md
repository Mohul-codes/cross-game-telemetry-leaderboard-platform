# ADR 005: Non-Blocking Kafka Retries, Dead Letter Topics, and Ordering Trade-Offs

- **Status**: Accepted
- **Date**: 2026-11-28
- **Decision Makers**: Platform Architecture

## Context

Kafka consumer groups (`statistics-group`, `leaderboard-group`, `achievement-group`) process telemetry events continuously across six partitions of `match.completed.v1`. Two failure classes must be handled cleanly without halting healthy traffic:
1. **Transient infrastructure failures** (brief PostgreSQL connection blip, Redis timeout, transient deadlock): Should retry with backoff and succeed automatically once the dependency recovers.
2. **Non-recoverable / poison messages** (malformed JSON, schema deserialization error, invalid domain payload): Retrying them indefinitely blocks the entire partition and causes unbounded consumer lag.

Additionally, partitioning by `gameId` instead of `playerId` introduces subtle ordering semantics for cross-game and streak-based calculations.

## Decision

### 1. Non-Blocking `@RetryableTopic` with Exponential Backoff & DLT

All Kafka consumers configure Spring Kafka 4.1 non-blocking retry topics:
- **Attempts**: `4` total (`1` initial attempt + `3` retries).
- **Backoff**: `1,000 ms` -> `2,000 ms` -> `4,000 ms` (`multiplier = 2.0`).
- **Retry Topics**: `match.completed.v1-retry-0`, `match.completed.v1-retry-1`, `match.completed.v1-retry-2`.
- **Dead Letter Topic**: `match.completed.v1.dlt` (preserving original headers, exception class/message, and W3C `traceparent`).
- **Poison-Message Fast Bypass**: `DeserializationException`, `MessageConversionException`, `IllegalArgumentException`, and `ValidationException` are excluded from retry and routed immediately to `match.completed.v1.dlt` so malformed records never waste retry cycles or stall partition consumers.

### 2. Partition Key (`gameId`) and Ordering Trade-Offs

`MatchCompletedEvent` records are partitioned by `gameId`:
- **Advantage**: All matches for a given game (e.g., `valorant`, `apex-legends`, `ea-fc-25`) stay ordered within a single partition and localize leaderboard/stat updates per game.
- **Known Limitation 1 — Non-Blocking Retry Reordering**: Moving a failed event to a `-retry-*` topic allows newer events in the same partition to overtake it.
- **Known Limitation 2 — Cross-Game Ordering**: A player participating in two different games has events distributed across different partitions, which can arrive out of global chronological order.

### 3. Event-Time Win-Streak Guard (`achievement-service`)

To protect `WIN_STREAK_5` against out-of-order delivery caused by retries or cross-game partitions:
- `achievement_db.player_win_streaks` records `(player_id, current_streak, max_streak, last_event_at)`.
- When evaluating a match event with timestamp `completedAt`:
  - If `last_event_at IS NULL` or `completedAt >= last_event_at`: update `current_streak` (`+1` on win, `0` on loss), `max_streak = GREATEST(max_streak, current_streak)`, and `last_event_at = completedAt`.
  - If `completedAt < last_event_at` (late/out-of-order arrival): **do not corrupt or reset** `current_streak`; leave streak state intact while still updating commutative achievements (`FIRST_BLOOD`, `CENTURION_100_KILLS`, `CROSS_GAME_VETERAN`, `FLAWLESS_VICTORY`, `ASSIST_MASTER_50`).
- **Explicit Limitation**: Because late-arriving historical wins are ignored for streak mutation rather than re-folding the full match history, an out-of-order arrival that splits a 5-win sequence could under-count a streak. Full exact retrospective streak reconstruction would require event-sourcing or window-state replay from `match_db`, which is documented as a deliberate trade-off for simplicity and bounded O(1) state per player.

## Alternatives Considered

- **Blocking `DefaultErrorHandler` retries**: Preserves strict partition ordering during retries, but pauses consumption for every other player in that partition for 7+ seconds per failing record.
- **Partitioning by `playerId`**: Not directly possible for multi-player match events (`players[]` contains up to 100 distinct `playerId`s per match) without exploding every match into N separate events.

## Consequences

### Positive
- Transient DB/Redis blips self-heal automatically without blocking healthy events (verified in `StatisticsReliabilityIT`, Scenario A).
- Poison payloads are quarantined immediately in `match.completed.v1.dlt` with diagnostic headers (verified in `StatisticsReliabilityIT`, Scenario D).
- Out-of-order arrivals never corrupt an active win streak or trigger spurious resets.

### Negative
- Requires monitoring DLT volume and lag via Prometheus/Grafana alerts and an operator replay procedure once root causes are fixed.
- Strict global chronological ordering across retries and multiple games is not guaranteed; consumers must rely on commutative aggregations (`+kills`, `+wins`) or event-time guards.
