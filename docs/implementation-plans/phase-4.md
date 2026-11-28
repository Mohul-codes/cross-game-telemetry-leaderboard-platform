# Phase 4 Implementation Plan — Statistics, Leaderboard & Achievement Services

## Objective
Implement the three downstream event-driven microservices (`statistics-service`, `leaderboard-service`, `achievement-service`), their database migrations, Redis Lua atomic score encoding, gRPC server/client bindings, Kafka retry/DLT reliability, failure-recovery integration tests (Scenarios A, B, D), and the end-to-end smoke script (`scripts/e2e-smoke.sh`).

## Expected Deliverables
- `statistics-service/` (port `8083`, database `stats_db`, group `statistics-group`):
  - Flyway `V1__init_stats_schema.sql` (`player_game_stats`, `processed_events`).
  - Atomic `ON CONFLICT DO NOTHING` deduplication + `INSERT ... ON CONFLICT (player_id, game_id) DO UPDATE` upsert.
  - Read-time derived `kd_ratio` and `win_rate`.
  - `@RetryableTopic` (4 attempts, 1s/2s/4s, `.dlt`), `ErrorHandlingDeserializer`, non-retryable poison-message routing to `match.completed.v1.dlt`.
  - Testcontainers integration tests for Scenarios A, B, and D.
- `leaderboard-service/` (ports `8084` HTTP, `9084` gRPC, Redis 7, group `leaderboard-group`):
  - Exact integer composite score encoding: `points * 2^27 + (2^27 - 1 - secondsSinceEpoch2026)` with bounds validation (`0 <= points <= 2^26`, 4-year epoch window starting `2026-01-01T00:00:00Z`).
  - Single atomic Redis Lua script performing `SET processed:lb:{eventId} 1 NX EX 604800`, reading existing points, adding `scoreDelta`, re-encoding with `completedAt`, and updating global, regional, and seasonal sorted sets.
  - REST endpoints (`global`, `region`, `season`, `rank` with +/- 5 neighbours via `ZREVRANK`/`ZREVRANGE WITHSCORES`, and `friends` via gRPC `GetFriendIds` 500ms deadline + single `ZMSCORE` with in-memory sort, zero `ZINTERSTORE`).
  - Complete `LeaderboardService` gRPC server (`GetPlayerRank`, `GetTopPlayers`).
  - `leaderboard.query.latency` Prometheus histogram tagged by `boardType`.
  - Unit & Redis/Kafka Testcontainers integration tests (rank accuracy, tie-breaking, >100,000 points, idempotency, friends query).
- `achievement-service/` (port `8085`, database `achievement_db`, group `achievement-group`):
  - Flyway `V1__init_achievement_schema.sql` (`achievement_definitions` seeded with all 6 achievements, `player_achievements`, `player_progress`, `player_games`, `processed_events`).
  - Strategy pattern `AchievementRule` interface with 6 independent implementations (`FIRST_BLOOD`, `CENTURION_100_KILLS`, `WIN_STREAK_5`, `CROSS_GAME_VETERAN`, `FLAWLESS_VICTORY`, `ASSIST_MASTER_50`).
  - Transactional progress + unlock evaluation with event-time win-streak protection (`completedAt < last_event_at` does not mutate `current_win_streak`).
  - Metric `achievements.unlocked` tagged by `code`.
  - Unit tests for all 6 rules + PostgreSQL/Kafka Testcontainers integration test.
- `scripts/e2e-smoke.sh`: Complete 16-step end-to-end acceptance script with bounded polling.

## Files & Modules Affected
- Root `pom.xml` (register `statistics-service`, `leaderboard-service`, `achievement-service`).
- `statistics-service/**`, `leaderboard-service/**`, `achievement-service/**`, `scripts/e2e-smoke.sh`.
