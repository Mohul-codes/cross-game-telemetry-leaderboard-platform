# Phase 6 Implementation Plan — Real Performance Benchmarking (k6)

## Objective
Implement reproducible load-testing workloads using k6 (local or `grafana/k6:1.8.3` container) exercising the real API Gateway (`loadtest` profile) and all downstream microservices after seeding 10,000 players into `player_db` and populating leaderboards exclusively via `POST /api/v1/matches/complete`.

## Expected Deliverables
- `load-tests/seed-10k-players.sql`: Tooling-only SQL seed using PostgreSQL `generate_series(1, 10000)` with one precomputed BCrypt hash, deterministic UUIDs, and balanced `APAC`/`EU`/`NA` regions.
- `load-tests/seed-matches-via-api.js`: Populates leaderboard & stats data strictly through `POST /api/v1/matches/complete` (zero direct Redis writes).
- `load-tests/match-ingestion.js`: Constant-arrival-rate workload (>= 60s sustained after warm-up).
- `load-tests/leaderboard-queries.js`: Concurrent global, regional, seasonal, and rank queries.
- `load-tests/stats-queries.js`: JWT-authenticated player statistics queries.
- `load-tests/mixed-traffic.js`: Combined constant-arrival-rate read/write, sustained concurrent load, and short burst traffic scenarios.
- `load-tests/run-benchmarks.sh`: Orchestrates k6 runs (via container fallback `grafana/k6:1.8.3`), preserves raw k6 summary JSON artifacts in `load-tests/results/`, and snapshots Prometheus/container metrics.
- `docs/BENCHMARKS.md`: Documents exact workload parameters, hardware specs, Docker memory limits, bottleneck analysis, and honest execution status (zero fabricated numbers).

## Files & Modules Affected
- `load-tests/**`
- `docs/implementation-plans/phase-6.md`
- `docs/BENCHMARKS.md`
