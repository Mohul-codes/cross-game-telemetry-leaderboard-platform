#!/usr/bin/env bash
set -euo pipefail

# Runs all k6 benchmark scenarios against the running stack (loadtest profile)
# using local k6 or pinned grafana/k6:1.8.3 container, preserving JSON artifacts.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULTS_DIR="${SCRIPT_DIR}/results"
mkdir -p "${RESULTS_DIR}"

GATEWAY_URL="${GATEWAY_URL:-http://host.docker.internal:8080}"
GAME_SERVER_API_KEY="${GAME_SERVER_API_KEY:-change_me_valorant_key}"

run_k6() {
    local script_name="$1"
    local summary_file="${RESULTS_DIR}/${script_name%.js}-summary.json"
    echo "=== Running k6 workload: ${script_name} ==="
    if command -v k6 >/dev/null 2>&1; then
        GATEWAY_URL="${GATEWAY_URL}" GAME_SERVER_API_KEY="${GAME_SERVER_API_KEY}" \
            k6 run --summary-export="${summary_file}" "${SCRIPT_DIR}/${script_name}"
    elif command -v docker >/dev/null 2>&1; then
        docker run --rm --add-host=host.docker.internal:host-gateway \
            -e GATEWAY_URL="${GATEWAY_URL}" \
            -e GAME_SERVER_API_KEY="${GAME_SERVER_API_KEY}" \
            -v "${SCRIPT_DIR}:/scripts:ro" \
            -v "${RESULTS_DIR}:/results" \
            grafana/k6:1.8.3 run --summary-export="/results/${script_name%.js}-summary.json" "/scripts/${script_name}"
    else
        echo "ERROR: Neither k6 nor docker is available in this environment." >&2
        exit 1
    fi
}

echo "1. Seeding 10,000 players into player_db..."
docker exec -i telemetry-postgres psql -U "${POSTGRES_SUPERUSER:-postgres}" -d player_db < "${SCRIPT_DIR}/seed-10k-players.sql"

echo "2. Populating leaderboards strictly via POST /api/v1/matches/complete..."
run_k6 "seed-matches-via-api.js"

echo "3. Executing benchmark workloads..."
run_k6 "match-ingestion.js"
run_k6 "leaderboard-queries.js"
run_k6 "stats-queries.js"
run_k6 "mixed-traffic.js"

echo "4. Capturing container resource snapshot..."
docker stats --no-stream > "${RESULTS_DIR}/docker-stats.txt" || true
curl -sf "http://localhost:9090/api/v1/query?query=hikaricp_connections_active" > "${RESULTS_DIR}/prometheus-hikari.json" || true
curl -sf "http://localhost:9090/api/v1/query?query=kafka_consumer_fetch_manager_records_lag_max" > "${RESULTS_DIR}/prometheus-kafka-lag.json" || true

echo "Benchmark artifacts written to ${RESULTS_DIR}"
