import http from 'k6/http';
import { check } from 'k6';

const GATEWAY = __ENV.GATEWAY_URL || 'http://host.docker.internal:8080';
const API_KEY = __ENV.GAME_SERVER_API_KEY || 'change_me_valorant_key';
const GAMES = ['valorant', 'apex', 'fifa'];
const REGIONS = ['APAC', 'EU', 'NA'];

function deterministicPlayerUuid(index) {
  return `00000000-0000-4000-8000-${index.toString(16).padStart(12, '0')}`;
}

export const options = {
  scenarios: {
    // 1. Warm-up + sustained constant-arrival-rate mixed traffic
    mixed_sustained: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.MIXED_RPS || 100),
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 50,
      maxVUs: 150,
      exec: 'mixedWorkload',
    },
    // 2. Sustained concurrent VUs
    sustained_concurrent: {
      executor: 'constant-vus',
      startTime: '65s',
      vus: 40,
      duration: '45s',
      exec: 'mixedWorkload',
    },
    // 3. Short burst traffic
    short_burst: {
      executor: 'ramping-arrival-rate',
      startTime: '115s',
      startRate: 50,
      timeUnit: '1s',
      preAllocatedVUs: 60,
      maxVUs: 200,
      stages: [
        { target: 250, duration: '15s' },
        { target: 250, duration: '15s' },
        { target: 50, duration: '10s' },
      ],
      exec: 'mixedWorkload',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.02'],
    http_req_duration: ['p(95)<300'],
  },
};

export function setup() {
  const loginRes = http.post(
    `${GATEWAY}/api/v1/auth/login`,
    JSON.stringify({ usernameOrEmail: 'lt_player_00001', password: 'LoadTestPass123!' }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  return { token: loginRes.status === 200 ? loginRes.json('accessToken') : '' };
}

export function mixedWorkload(data) {
  const r = Math.random();
  const game = GAMES[Math.floor(Math.random() * GAMES.length)];

  if (r < 0.25) {
    // 25% match ingestion writes
    const base = Math.floor(Math.random() * 9990) + 1;
    const payload = JSON.stringify({
      gameId: game,
      region: REGIONS[base % 3],
      seasonId: '2026-S1',
      externalMatchId: `mixed-${__VU}-${__ITER}-${Date.now()}-${Math.floor(Math.random() * 1e6)}`,
      completedAt: new Date().toISOString(),
      participants: [
        { playerId: deterministicPlayerUuid(base), kills: 12, deaths: 4, assists: 5, scoreDelta: 220, won: true },
        { playerId: deterministicPlayerUuid(base + 1), kills: 6, deaths: 8, assists: 3, scoreDelta: 80, won: false },
      ],
    });
    const res = http.post(`${GATEWAY}/api/v1/matches/complete`, payload, {
      headers: { 'Content-Type': 'application/json', 'X-Api-Key': API_KEY },
    });
    check(res, { 'mixed write 201': (resp) => resp.status === 201 });
  } else if (r < 0.75) {
    // 50% leaderboard reads
    const res = http.get(`${GATEWAY}/api/v1/leaderboards/${game}/global?top=50`);
    check(res, { 'mixed lb 200': (resp) => resp.status === 200 });
  } else {
    // 25% authenticated player stats reads
    const pid = deterministicPlayerUuid(Math.floor(Math.random() * 5000) + 1);
    const res = http.get(`${GATEWAY}/api/v1/stats/${pid}`, {
      headers: { Authorization: `Bearer ${data.token}` },
    });
    check(res, { 'mixed stats 200': (resp) => resp.status === 200 });
  }
}
