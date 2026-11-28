# Performance Benchmarks

## Execution Status: BLOCKED (No Docker Daemon in Build Environment)

Per strict anti-fabrication policy, **zero performance numbers have been invented or estimated below**. Every k6 workload script, SQL 10,000-player seed script, and metrics capture script is implemented and ready to run on a Docker-capable host or AWS EC2 instance.

### Build / Inspection Environment Details
- **Kernel**: `Linux 4.19.0-gvisor x86_64` (isolated sandbox without Docker Engine or container runtime)
- **CPU**: 4 vCPU
- **Memory**: 12 GiB RAM (0 swap)
- **Disk**: 189 GiB available
- **Date**: 2026-11-28
- **Blocker**: `docker: NOT FOUND` and `k6: NOT FOUND`; cannot launch PostgreSQL 17, Redis 7, Kafka 4.4, or the 6 Spring Boot services for live load generation.

## Designed Target Environment & Container Resource Limits
Configured in `infra/docker-compose.yml` for a 16 GiB RAM developer laptop or 4 vCPU / 16 GiB EC2 instance:

| Component | Memory Limit | JVM Heap / Key Limit |
|---|---|---|
| `api-gateway` | 512 MB | `-Xms128m -Xmx256m` (Netty WebFlux, `loadtest` profile: 500 rps / 1000 burst) |
| `player-service` | 512 MB | `-Xms128m -Xmx256m`, HikariCP max 12 |
| `match-service` | 512 MB | `-Xms128m -Xmx256m`, HikariCP max 12, outbox poll 200 ms |
| `statistics-service` | 512 MB | `-Xms128m -Xmx256m`, HikariCP max 12 |
| `leaderboard-service` | 512 MB | `-Xms128m -Xmx256m`, Redis Lua atomic script |
| `achievement-service` | 512 MB | `-Xms128m -Xmx256m`, HikariCP max 12 |
| `postgres` (17.12-alpine) | 768 MB | `max_connections=100`, `shared_buffers=256MB` |
| `redis` (7.4.12-alpine) | 256 MB | `--maxmemory 192mb --appendonly yes` |
| `kafka` (4.4.0 KRaft) | 768 MB | `-Xms256m -Xmx512m`, 6 partitions |
| Observability stack (`otel`, `tempo`, `prometheus`, `grafana`, `kafka-ui`) | 1.54 GB combined | Dev tracing 100% sampling |

## Implemented k6 Workloads (`load-tests/`)

| Scenario | Script | Executor | Warm-up | Sustained Duration | Target Rate / VUs |
|---|---|---|---|---|---|
| 10k Player Seed | `seed-10k-players.sql` | PostgreSQL `generate_series` | N/A | One-shot | 10,000 rows |
| API-Only Leaderboard Seed | `seed-matches-via-api.js` | Shared iterations | N/A | One-shot | 1,000 matches via `POST /api/v1/matches/complete` |
| Match Ingestion | `match-ingestion.js` | `constant-arrival-rate` | 15s @ 20 rps | 60s | 60 rps (configurable via `TARGET_RPS`) |
| Leaderboard Queries | `leaderboard-queries.js` | `constant-arrival-rate` | 15s @ 50 rps | 60s | 200 rps |
| Player Statistics Queries | `stats-queries.js` | `constant-arrival-rate` | N/A | 60s | 120 rps (JWT authenticated) |
| Mixed + Sustained + Burst | `mixed-traffic.js` | `constant-arrival-rate` + `constant-vus` + `ramping-arrival-rate` | Included | 60s + 45s + 40s | 100 rps mixed, 40 VUs sustained, 250 rps burst |

## Measurement Results Template (Populate via `bash load-tests/run-benchmarks.sh`)

| Workload | Total Reqs | Achieved RPS | Error % | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Max (ms) | Status |
|---|---|---|---|---|---|---|---|---|---|
| Match Ingestion | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | BLOCKED (No Docker) |
| Leaderboard Queries | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | BLOCKED (No Docker) |
| Statistics Queries | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | BLOCKED (No Docker) |
| Mixed / Sustained / Burst | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | *NOT RUN* | BLOCKED (No Docker) |

### System Resource Metrics Template
- **Kafka consumer lag (`kafka_consumer_fetch_manager_records_lag_max`)**: *NOT RUN (BLOCKED)*
- **JVM Heap (`jvm_memory_used_bytes{area="heap"}`)**: *NOT RUN (BLOCKED)*
- **CPU & Container Memory (`docker stats`)**: *NOT RUN (BLOCKED)*
- **HikariCP Pool Utilization (`hikaricp_connections_active`)**: *NOT RUN (BLOCKED)*
- **Redis Memory (`INFO memory`)**: *NOT RUN (BLOCKED)*

## Expected Bottlenecks & Single-Instance Architectural Trade-offs
1. **Synchronous gRPC Validation on Match Ingestion**: Every non-duplicate `POST /api/v1/matches/complete` invokes `PlayerService.ValidatePlayers` over gRPC (1s deadline) before committing `matches` + `match_participants` + `match_outbox`. Under high write concurrency, `player_db` connection pool saturation or gRPC tail latency directly impacts write p99.
2. **Single PostgreSQL Instance Sharing Four Databases**: While logical isolation is strictly enforced via distinct databases and users, all four databases share one disk IOPS queue and `max_connections=100` in single-node Compose/EC2 topologies.
3. **Outbox Polling Latency Floor**: The 200 ms scheduled poller adds an expected ~100 ms average (up to ~200 ms) asynchronous propagation delay before events enter Kafka, trading sub-10ms dual-write latency for guaranteed transactional durability.
4. **Redis Single-Threaded Execution**: The atomic Lua script executes in microseconds per match event, keeping ZSET reads (`ZREVRANK`/`ZREVRANGE`/`ZMSCORE`) fast, while `appendonly yes` fsync policy influences write latency on EBS/local SSDs.
5. **Single-Instance Limit**: Running all 6 services + Postgres + Redis + Kafka + observability on one 16 GB host creates CPU contention during sustained bursts and offers no multi-AZ high availability.
