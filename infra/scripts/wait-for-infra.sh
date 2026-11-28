#!/usr/bin/env bash
set -euo pipefail

# Condition-based health polling for local Docker Compose infrastructure.
TIMEOUT_SECONDS="${TIMEOUT_SECONDS:-120}"
INTERVAL_SECONDS=3

wait_for_http() {
    local name="$1"
    local url="$2"
    local elapsed=0
    while ! curl -sf "${url}" >/dev/null 2>&1; do
        if (( elapsed >= TIMEOUT_SECONDS )); then
            echo "ERROR: ${name} (${url}) did not become ready within ${TIMEOUT_SECONDS}s" >&2
            return 1
        fi
        sleep "${INTERVAL_SECONDS}"
        elapsed=$((elapsed + INTERVAL_SECONDS))
    done
    echo "READY: ${name} (${url})"
}

wait_for_http "Prometheus" "http://localhost:9090/-/ready"
wait_for_http "Tempo" "http://localhost:3200/ready"
wait_for_http "Grafana" "http://localhost:3000/api/health"
wait_for_http "OTel Collector" "http://localhost:13133/"
wait_for_http "Kafka UI" "http://localhost:8090/actuator/health"
echo "All HTTP observability & messaging endpoints are healthy."
