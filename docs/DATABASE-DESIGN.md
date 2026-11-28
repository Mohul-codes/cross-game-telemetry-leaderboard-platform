# Database Design & Isolation Architecture

## 1. Database-Per-Service Isolation Model

The platform enforces strict logical and credential isolation across four PostgreSQL 17 databases (hosted on a shared PostgreSQL 17.12 instance in local/single-EC2 topologies, and independently separable to 4 dedicated RDS instances in cloud scale-out):

| Service | Database | Dedicated Role | Cross-DB Access | Migration Tool |
|---|---|---|---|---|
| `player-service` | `player_db` | `player_user` | **DENIED** (`REVOKE ALL ON DATABASE ... FROM PUBLIC`) | Flyway `12.4.0` |
| `match-service` | `match_db` | `match_user` | **DENIED** | Flyway `12.4.0` |
| `statistics-service` | `stats_db` | `stats_user` | **DENIED** | Flyway `12.4.0` |
| `achievement-service` | `achievement_db` | `achievement_user` | **DENIED** | Flyway `12.4.0` |
| `leaderboard-service` | Redis 7 (`ZSET`) | Redis `requirepass` | No PostgreSQL access | Atomic Lua script |

Enforcement is initialized in `infra/postgres/01-init-databases.sh` and verified automatically by `DatabaseIsolationIT`, which asserts that `player_user` receives a PostgreSQL permission error when attempting to connect to `match_db`, `stats_db`, or `achievement_db`.

### Connection Pool Budget (HikariCP)
- PostgreSQL `max_connections = 150`
- Each JDBC service defaults to `HIKARI_MAX_POOL_SIZE = 12` (`4 services x 12 = 48` baseline connections, leaving `>100` connections of headroom for migrations, admin queries, and horizontal replicas).
- Every JPA service sets `spring.jpa.open-in-view=false` and `spring.jpa.hibernate.ddl-auto=validate` so Flyway owns 100% of DDL evolution.

---

## 2. `player_db` (`player-service`)

### Entity-Relationship Diagram

```mermaid
erDiagram
    players {
        UUID id PK
        VARCHAR_32 username UK
        VARCHAR_255 email UK
        VARCHAR_255 password_hash
        VARCHAR_64 display_name
        VARCHAR_16 region
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    friendships {
        UUID id PK
        UUID requester_id FK
        UUID addressee_id FK
        VARCHAR_16 status
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    players ||--o{ friendships : "requests (requester_id)"
    players ||--o{ friendships : "receives (addressee_id)"
```

### Schema & Index Design (`player-service/src/main/resources/db/migration/V1__init_player_schema.sql`)
- **`players`**:
  - Unique constraints on `username` and `email` support fast login lookups (`O(log N)` B-tree index scan).
  - `password_hash` stores BCrypt hashes (never returned in DTOs or gRPC responses).
- **`friendships`**:
  - `CHECK (requester_id <> addressee_id)` prevents self-friending.
  - `CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED'))` enforces valid friendship states.
  - Normalized pair uniqueness (`UNIQUE (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id))`) prevents duplicate A->B and B->A rows.
  - Indexes on `(requester_id, status)` and `(addressee_id, status)` accelerate `PlayerService.GetFriendIds` (`ACCEPTED` only) under the 500 ms gRPC budget.

---

## 3. `match_db` (`match-service`)

### Entity-Relationship Diagram

```mermaid
erDiagram
    matches {
        UUID id PK
        VARCHAR_128 external_match_id UK
        VARCHAR_64 game_id
        VARCHAR_32 mode
        VARCHAR_16 region
        VARCHAR_32 season
        INTEGER duration_seconds
        TIMESTAMPTZ completed_at
        TIMESTAMPTZ created_at
    }

    match_player_results {
        UUID id PK
        UUID match_id FK
        UUID player_id
        INTEGER kills
        INTEGER deaths
        INTEGER assists
        INTEGER score
        INTEGER placement
        BOOLEAN won
    }

    outbox_events {
        UUID id PK
        UUID event_id UK
        UUID aggregate_id
        VARCHAR_128 topic
        VARCHAR_64 partition_key
        JSONB payload
        VARCHAR_128 traceparent
        TIMESTAMPTZ created_at
        TIMESTAMPTZ published_at
    }

    matches ||--|{ match_player_results : "contains"
    matches ||--|| outbox_events : "emits atomically"
```

### Schema, Transaction Boundary & Index Design (`match-service/src/main/resources/db/migration/V1__init_match_schema.sql`)
- **Single ACID Transaction**: `MatchPersistenceService` inserts 1 row into `matches`, `N` rows into `match_player_results`, and 1 row into `outbox_events` atomically.
- **Ingestion Idempotency**: `UNIQUE (external_match_id)` prevents duplicate ingestion even under concurrent game-server retries; concurrent collisions are caught via `DataIntegrityViolationException` and resolved cleanly to `200 OK`.
- **Partial Outbox Index**:
  ```sql
  CREATE INDEX idx_outbox_unpublished
      ON outbox_events (created_at ASC)
      WHERE published_at IS NULL;
  ```
  Allows `OutboxPublisher` (`SELECT ... WHERE published_at IS NULL ORDER BY created_at ASC LIMIT 50 FOR UPDATE SKIP LOCKED`) to execute an **Index Scan** strictly over unpublished rows regardless of total historical table size.
- **Lookup Indexes**: `idx_matches_game_completed (game_id, completed_at DESC)` and `idx_match_results_player (player_id, match_id)` optimize match history queries.

---

## 4. `stats_db` (`statistics-service`)

### Entity-Relationship Diagram

```mermaid
erDiagram
    processed_events {
        UUID event_id PK
        TIMESTAMPTZ processed_at
    }

    player_game_stats {
        UUID player_id PK
        VARCHAR_64 game_id PK
        BIGINT matches_played
        BIGINT wins
        BIGINT losses
        BIGINT kills
        BIGINT deaths
        BIGINT assists
        BIGINT total_score
        INTEGER best_score
        TIMESTAMPTZ last_match_at
        TIMESTAMPTZ updated_at
    }
```

### Schema & Concurrency Design (`statistics-service/src/main/resources/db/migration/V1__init_stats_schema.sql`)
- **Atomic Deduplication**: `INSERT INTO processed_events (event_id, processed_at) VALUES (:eventId, NOW()) ON CONFLICT (event_id) DO NOTHING`.
- **Lock-Free Atomic Upsert**: Rather than JPA read-modify-write (which causes lost updates under concurrent matches for the same player), `statistics-service` executes native PostgreSQL upserts:
  ```sql
  INSERT INTO player_game_stats (player_id, game_id, matches_played, wins, losses, kills, deaths, assists, total_score, best_score, last_match_at, updated_at)
  VALUES (:playerId, :gameId, 1, :win, :loss, :kills, :deaths, :assists, :score, :score, :completedAt, NOW())
  ON CONFLICT (player_id, game_id) DO UPDATE SET
      matches_played = player_game_stats.matches_played + 1,
      wins           = player_game_stats.wins + EXCLUDED.wins,
      losses         = player_game_stats.losses + EXCLUDED.losses,
      kills          = player_game_stats.kills + EXCLUDED.kills,
      deaths         = player_game_stats.deaths + EXCLUDED.deaths,
      assists        = player_game_stats.assists + EXCLUDED.assists,
      total_score    = player_game_stats.total_score + EXCLUDED.total_score,
      best_score     = GREATEST(player_game_stats.best_score, EXCLUDED.best_score),
      last_match_at  = GREATEST(player_game_stats.last_match_at, EXCLUDED.last_match_at),
      updated_at     = NOW();
  ```
- **Derived Metrics at Read Time**: `kdRatio = deaths == 0 ? kills : kills / deaths` and `winRate = matchesPlayed == 0 ? 0.0 : wins / matchesPlayed` are computed deterministically at read time to avoid floating-point drift.
- **Composite PK `(player_id, game_id)`**: Serves both single-game (`WHERE player_id = ? AND game_id = ?`) and cross-game summary (`WHERE player_id = ?`) queries via a single B-tree index scan.

---

## 5. `achievement_db` (`achievement-service`)

### Entity-Relationship Diagram

```mermaid
erDiagram
    processed_events {
        UUID event_id PK
        TIMESTAMPTZ processed_at
    }

    achievements {
        VARCHAR_64 code PK
        VARCHAR_128 name
        TEXT description
        INTEGER target_value
        INTEGER points
    }

    player_achievements {
        UUID player_id PK
        VARCHAR_64 achievement_code PK,FK
        INTEGER progress
        BOOLEAN unlocked
        TIMESTAMPTZ unlocked_at
        TIMESTAMPTZ updated_at
    }

    player_achievement_counters {
        UUID player_id PK
        BIGINT total_kills
        BIGINT total_assists
        INTEGER current_win_streak
        INTEGER max_win_streak
        TIMESTAMPTZ last_event_at
        TIMESTAMPTZ updated_at
    }

    player_games_played {
        UUID player_id PK
        VARCHAR_64 game_id PK
        TIMESTAMPTZ first_played_at
    }

    achievements ||--o{ player_achievements : "defines"
```

### Seeded Achievement Catalog (`achievement-service/src/main/resources/db/migration/V1__init_achievement_schema.sql`)

| Code | Name | Target | Rule Semantics |
|---|---|---|---|
| `FIRST_BLOOD` | First Blood | `1` | Cumulative kills `>= 1` |
| `CENTURION_100_KILLS` | Centurion | `100` | Cumulative kills `>= 100` |
| `WIN_STREAK_5` | Unstoppable | `5` | Consecutive wins `>= 5` (event-time guarded by `last_event_at`) |
| `CROSS_GAME_VETERAN` | Cross-Game Veteran | `3` | Distinct games played in `player_games_played` `>= 3` |
| `FLAWLESS_VICTORY` | Flawless Victory | `1` | Single match with `won = true` and `deaths = 0` |
| `ASSIST_MASTER_50` | Assist Master | `50` | Cumulative assists `>= 50` |

### Query Plan Verification Note
> Local `EXPLAIN ANALYZE` execution against a live seeded PostgreSQL container is currently **BLOCKED** in the autonomous sandbox due to the absence of Docker. All hot-path queries (`outbox_events` partial index scan, `player_game_stats` composite PK lookup, `friendships` dual-column status index scan, `matches(external_match_id)` unique index lookup) are explicitly designed to resolve via B-tree Index Scans with zero sequential scans on high-cardinality tables. Run `EXPLAIN (ANALYZE, BUFFERS)` against `postgres:17.12-alpine` after executing `load-tests/seed-10k-players.sql` in a Docker-enabled host to capture environment-specific timings.
