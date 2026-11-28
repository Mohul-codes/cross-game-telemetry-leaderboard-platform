#!/usr/bin/env bash
set -euo pipefail

# =============================================================================
# End-to-End Acceptance Smoke Test (16-step verification through API Gateway)
# Fails with non-zero exit code if any acceptance assertion fails.
# =============================================================================

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
GAME_API_KEY="${GAME_API_KEY:-change_me_valorant_key}"
KAFKA_CONTAINER="${KAFKA_CONTAINER:-telemetry-kafka}"
POLL_TIMEOUT_SECONDS="${POLL_TIMEOUT_SECONDS:-30}"
SUFFIX="$(date +%s)"

require_cmd() {
    command -v "$1" >/dev/null 2>&1 || { echo "ERROR: required command '$1' not found" >&2; exit 1; }
}
require_cmd curl
require_cmd python3

json_get() {
    python3 -c "import sys,json; data=json.load(sys.stdin); print($1)"
}

poll_until() {
    local desc="$1"
    local cmd="$2"
    local elapsed=0
    while ! eval "${cmd}"; do
        if (( elapsed >= POLL_TIMEOUT_SECONDS )); then
            echo "FAIL: Timed out waiting for: ${desc}" >&2
            exit 1
        fi
        sleep 1
        elapsed=$((elapsed + 1))
    done
    echo "PASS: ${desc}"
}

echo "=== Step 1-2: Register 3 players and obtain RS256 JWTs ==="
register_and_login() {
    local user="$1"
    local region="$2"
    local reg_resp
    reg_resp=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/auth/register" \
        -H "Content-Type: application/json" \
        -d "{\"username\":\"${user}_${SUFFIX}\",\"email\":\"${user}_${SUFFIX}@smoke.local\",\"password\":\"SmokePass123!\",\"region\":\"${region}\"}")
    local pid
    pid=$(echo "${reg_resp}" | json_get "data['playerId']")

    local login_resp
    login_resp=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/auth/login" \
        -H "Content-Type: application/json" \
        -d "{\"usernameOrEmail\":\"${user}_${SUFFIX}\",\"password\":\"SmokePass123!\"}")
    local jwt
    jwt=$(echo "${login_resp}" | json_get "data['accessToken']")
    echo "${pid}|${jwt}"
}

P1_PAIR=$(register_and_login "smoke_alice" "NA")
P2_PAIR=$(register_and_login "smoke_bob" "EU")
P3_PAIR=$(register_and_login "smoke_charlie" "APAC")

P1_ID="${P1_PAIR%%|*}"; P1_JWT="${P1_PAIR##*|}"
P2_ID="${P2_PAIR%%|*}"; P2_JWT="${P2_PAIR##*|}"
P3_ID="${P3_PAIR%%|*}"; P3_JWT="${P3_PAIR##*|}"
echo "PASS: Registered players P1=${P1_ID}, P2=${P2_ID}, P3=${P3_ID}"

echo "=== Step 3-4: Submit match through API Gateway (X-Api-Key) and verify HTTP 201 ==="
EXT_MATCH_ID="smoke-match-${SUFFIX}"
COMPLETED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
MATCH_PAYLOAD=$(cat <<EOF
{
  "gameId": "valorant",
  "region": "NA",
  "seasonId": "2026-S1",
  "externalMatchId": "${EXT_MATCH_ID}",
  "completedAt": "${COMPLETED_AT}",
  "participants": [
    {"playerId": "${P1_ID}", "kills": 12, "deaths": 0, "assists": 5, "scoreDelta": 500, "won": true},
    {"playerId": "${P2_ID}", "kills": 7, "deaths": 6, "assists": 4, "scoreDelta": 250, "won": false},
    {"playerId": "${P3_ID}", "kills": 4, "deaths": 8, "assists": 3, "scoreDelta": 100, "won": false}
  ]
}
EOF
)

HTTP_CODE=$(curl -s -o /tmp/smoke_match_1.json -w "%{http_code}" \
    -X POST "${GATEWAY_URL}/api/v1/matches/complete" \
    -H "Content-Type: application/json" \
    -H "X-Api-Key: ${GAME_API_KEY}" \
    -d "${MATCH_PAYLOAD}")
[[ "${HTTP_CODE}" == "201" ]] || { echo "FAIL: Expected HTTP 201 on first match submit, got ${HTTP_CODE}" >&2; cat /tmp/smoke_match_1.json >&2; exit 1; }
MATCH_ID=$(json_get "data['matchId']" < /tmp/smoke_match_1.json)
echo "PASS: Created matchId=${MATCH_ID} (HTTP 201)"

echo "=== Step 5: Verify statistics updates ==="
poll_until "Statistics updated for P1 (12 kills, 1 match, 1 win)" \
    "curl -sf -H 'Authorization: Bearer ${P1_JWT}' '${GATEWAY_URL}/api/v1/stats/${P1_ID}/games/valorant' | python3 -c \"import sys,json; d=json.load(sys.stdin); sys.exit(0 if d['kills']==12 and d['matchesPlayed']==1 and d['wins']==1 else 1)\""

echo "=== Step 6-8: Verify Global, Regional, and Seasonal leaderboards ==="
poll_until "Global leaderboard includes P1 with 500 points" \
    "curl -sf '${GATEWAY_URL}/api/v1/leaderboards/valorant/global?top=50' | python3 -c \"import sys,json; rows=json.load(sys.stdin); sys.exit(0 if any(r['playerId']=='${P1_ID}' and r['points']==500 for r in rows) else 1)\""

poll_until "Regional NA leaderboard includes P1 with 500 points" \
    "curl -sf '${GATEWAY_URL}/api/v1/leaderboards/valorant/region/NA?top=50' | python3 -c \"import sys,json; rows=json.load(sys.stdin); sys.exit(0 if any(r['playerId']=='${P1_ID}' and r['points']==500 for r in rows) else 1)\""

poll_until "Seasonal 2026-S1 leaderboard includes P1 with 500 points" \
    "curl -sf '${GATEWAY_URL}/api/v1/leaderboards/valorant/season/2026-S1?top=50' | python3 -c \"import sys,json; rows=json.load(sys.stdin); sys.exit(0 if any(r['playerId']=='${P1_ID}' and r['points']==500 for r in rows) else 1)\""

echo "=== Step 9: Verify achievements unlocked (FIRST_BLOOD & FLAWLESS_VICTORY) ==="
poll_until "Achievements FIRST_BLOOD and FLAWLESS_VICTORY unlocked for P1" \
    "curl -sf -H 'Authorization: Bearer ${P1_JWT}' '${GATEWAY_URL}/api/v1/achievements/${P1_ID}' | python3 -c \"import sys,json; codes={a['code'] for a in json.load(sys.stdin)['unlocked']}; sys.exit(0 if {'FIRST_BLOOD','FLAWLESS_VICTORY'}.issubset(codes) else 1)\""

echo "=== Step 10-14: Submit duplicate externalMatchId and verify HTTP 200 + zero double counting ==="
DUP_CODE=$(curl -s -o /tmp/smoke_match_2.json -w "%{http_code}" \
    -X POST "${GATEWAY_URL}/api/v1/matches/complete" \
    -H "Content-Type: application/json" \
    -H "X-Api-Key: ${GAME_API_KEY}" \
    -d "${MATCH_PAYLOAD}")
[[ "${DUP_CODE}" == "200" ]] || { echo "FAIL: Expected HTTP 200 on duplicate match submit, got ${DUP_CODE}" >&2; exit 1; }
DUP_MATCH_ID=$(json_get "data['matchId']" < /tmp/smoke_match_2.json)
[[ "${DUP_MATCH_ID}" == "${MATCH_ID}" ]] || { echo "FAIL: Duplicate returned different matchId" >&2; exit 1; }
sleep 2

curl -sf -H "Authorization: Bearer ${P1_JWT}" "${GATEWAY_URL}/api/v1/stats/${P1_ID}/games/valorant" \
    | python3 -c "import sys,json; d=json.load(sys.stdin); assert d['kills']==12 and d['matchesPlayed']==1, f'Double counted stats: {d}'"
curl -sf "${GATEWAY_URL}/api/v1/leaderboards/valorant/global?top=50" \
    | python3 -c "import sys,json; rows=json.load(sys.stdin); p=[r for r in rows if r['playerId']=='${P1_ID}']; assert len(p)==1 and p[0]['points']==500, f'Double scored lb: {p}'"
curl -sf -H "Authorization: Bearer ${P1_JWT}" "${GATEWAY_URL}/api/v1/achievements/${P1_ID}" \
    | python3 -c "import sys,json; d=json.load(sys.stdin); assert d['totalKills']==12 and len(d['unlocked'])==len({a['code'] for a in d['unlocked']}), f'Duplicate achievements: {d}'"
echo "PASS: Duplicate submission returned HTTP 200 with zero double-counting across stats, leaderboards, and achievements"

echo "=== Step 15-16: Inject poison message and confirm routing to match.completed.v1.dlt ==="
POISON_MARKER="smoke-poison-${SUFFIX}"
if command -v docker >/dev/null 2>&1 && docker ps --format '{{.Names}}' | grep -qx "${KAFKA_CONTAINER}"; then
    printf '%s:{malformed-json-poison-%s\n' "${POISON_MARKER}" "${SUFFIX}" \
        | docker exec -i "${KAFKA_CONTAINER}" /opt/kafka/bin/kafka-console-producer.sh \
            --bootstrap-server kafka:9092 \
            --topic match.completed.v1 \
            --property "parse.key=true" \
            --property "key.separator=:" >/dev/null

    poll_until "Poison message ${POISON_MARKER} routed to match.completed.v1.dlt" \
        "docker exec '${KAFKA_CONTAINER}' /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic match.completed.v1.dlt --from-beginning --timeout-ms 4000 2>/dev/null | grep -q 'malformed-json-poison-${SUFFIX}'"
else
    echo "FAIL: Docker container '${KAFKA_CONTAINER}' not running; cannot verify Kafka poison-message DLT routing" >&2
    exit 1
fi

rm -f /tmp/smoke_match_1.json /tmp/smoke_match_2.json
echo "=== ALL 16 END-TO-END SMOKE CHECKS PASSED ==="
