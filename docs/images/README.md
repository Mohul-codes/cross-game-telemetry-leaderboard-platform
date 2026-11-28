# Observability Evidence Screenshots

## Status: TODO (Environment Blocker — No Docker Daemon)

Per strict anti-fabrication rules, **no synthetic or mocked screenshots have been committed**.

When running on a Docker-capable developer machine or AWS EC2 host:

1. Start the full stack:
   ```bash
   docker compose -f infra/docker-compose.yml --profile infra --profile apps up --build -d
   bash scripts/e2e-smoke.sh
   ```
2. Capture the cross-service distributed trace in Grafana Explore -> Tempo (`http://localhost:3000/explore`) showing:
   `api-gateway -> match-service -> player-service (gRPC) -> match_outbox -> Kafka -> statistics-service / leaderboard-service / achievement-service`
   and save as:
   - `docs/images/trace-waterfall.png` *(TODO — requires live Docker Compose + Tempo runtime)*
3. Capture the provisioned **Cross-Game Telemetry & Leaderboard Overview** dashboard (`http://localhost:3000/d/telemetry-overview`) showing all 9 panels populated under traffic and save as:
   - `docs/images/grafana-overview.png` *(TODO — requires live Docker Compose + Prometheus/Grafana runtime)*
