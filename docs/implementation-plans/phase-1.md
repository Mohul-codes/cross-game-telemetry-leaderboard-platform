# Phase 1 Implementation Plan — Local Infrastructure & Observability Stack

## Objective
Provision the complete local Docker Compose infrastructure and observability stack optimized for a 16 GB RAM developer workstation using strictly pinned container images, isolated PostgreSQL 17 databases/users, Redis 7 AOF persistence, Apache Kafka 4.4 KRaft with a 6-partition topic, OpenTelemetry Collector, Grafana Tempo, Prometheus, and provisioned Grafana dashboards.

## Expected Deliverables
- `infra/docker-compose.yml` (`infra` profile with health checks, memory limits, restart policies, and named volumes).
- `infra/postgres/01-init-databases.sh` creating isolated databases (`player_db`, `match_db`, `stats_db`, `achievement_db`) and least-privilege roles (`player_user`, `match_user`, `stats_user`, `achievement_user`) with `REVOKE ALL ON DATABASE ... FROM PUBLIC`.
- `infra/otel/otel-collector-config.yaml` (OTLP gRPC 4317 & HTTP 4318 receivers -> batch -> Tempo OTLP exporter).
- `infra/tempo/tempo.yaml` (local trace storage + metrics generator).
- `infra/prometheus/prometheus.yml` (scrapes both Docker network service targets and `host.docker.internal` host-run targets).
- `infra/grafana/provisioning/datasources/datasources.yaml` (Prometheus + Tempo datasources with cross-linking).
- `infra/grafana/provisioning/dashboards/dashboards.yaml` and `telemetry-overview.json` with all 9 required observability panels.
- `infra/scripts/gen-jwt-keys.sh` and `infra/scripts/wait-for-infra.sh`.

## Files & Modules Affected
- `infra/docker-compose.yml`
- `infra/postgres/01-init-databases.sh`
- `infra/otel/otel-collector-config.yaml`
- `infra/tempo/tempo.yaml`
- `infra/prometheus/prometheus.yml`
- `infra/grafana/provisioning/**`
- `infra/scripts/gen-jwt-keys.sh`, `infra/scripts/wait-for-infra.sh`, `infra/keys/.gitkeep`

## Architectural Decisions
- **16 GB RAM Budget**: Infrastructure containers cap at ~3.3 GiB aggregate (`postgres` 768m, `kafka` 768m with `-Xms256m -Xmx512m`, `prometheus` 384m, `grafana` 384m, `redis`/`kafka-ui`/`otel-collector`/`tempo` 256m each), leaving ample room for six 512m JVM services (~3.0 GiB) plus host OS.
- **PostgreSQL Connection Budget**: `max_connections=100` across 4 JDBC services (`HIKARI_MAX_POOL_SIZE=12` -> 48 max app connections + 52 reserved for Flyway/admin/monitoring).
- **Kafka 4.x KRaft**: Single-broker combined controller+broker with dual listeners (`kafka:9092` internal, `localhost:29092` host) and a one-shot `kafka-init` container guaranteeing 6 partitions for `match.completed.v1` and `match.completed.v1.dlt`.

## Security Implications
- Database passwords and Redis password are injected via environment variables (never committed).
- `REVOKE ALL ON DATABASE ... FROM PUBLIC` guarantees service users cannot connect to any other service's database.
- `gen-jwt-keys.sh` writes `jwt-private.pem` with `chmod 600` inside `infra/keys/` (gitignored).

## Tests & Acceptance Criteria
- Validate `infra/scripts/gen-jwt-keys.sh` generates valid PKCS#8 RSA-2048 keys using `openssl`.
- Validate YAML and JSON syntax of all Compose, Prometheus, Tempo, OTel, and Grafana configs.
- Verify Docker Compose execution where Docker daemon is available (note: gVisor sandbox lacks Docker daemon; documented in `docs/DEVIATIONS.md`).
