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
    warmup: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.WARMUP_RPS || 20),
      timeUnit: '1s',
      duration: '15s',
      preAllocatedVUs: 20,
      maxVUs: 60,
    },
    sustained_ingestion: {
      executor: 'constant-arrival-rate',
      startTime: '15s',
      rate: Number(__ENV.TARGET_RPS || 60),
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 40,
      maxVUs: 120,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<250', 'p(99)<500'],
  },
};

export default function () {
  const idBase = (Math.floor(Math.random() * 9990) + 1);
  const participants = [];
  for (let i = 0; i < 5; i++) {
    participants.push({
      playerId: deterministicPlayerUuid(idBase + i),
      kills: Math.floor(Math.random() * 25),
      deaths: Math.floor(Math.random() * 15),
      assists: Math.floor(Math.random() * 12),
      scoreDelta: 25 + Math.floor(Math.random() * 300),
      won: i < 3,
    });
  }

  const payload = JSON.stringify({
    gameId: GAMES[idBase % GAMES.length],
    region: REGIONS[idBase % REGIONS.length],
    seasonId: '2026-S1',
    externalMatchId: `bench-${__VU}-${__ITER}-${Date.now()}-${Math.floor(Math.random() * 1e6)}`,
    completedAt: new Date().toISOString(),
    participants,
  });

  const res = http.post(`${GATEWAY}/api/v1/matches/complete`, payload, {
    headers: { 'Content-Type': 'application/json', 'X-Api-Key': API_KEY },
  });
  check(res, { 'status is 201': (r) => r.status === 201 });
}
