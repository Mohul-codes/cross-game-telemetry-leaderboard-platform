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
  vus: 20,
  iterations: Number(__ENV.SEED_MATCH_COUNT || 1000),
};

// Populates leaderboards and statistics strictly through POST /api/v1/matches/complete (never directly into Redis).
export default function () {
  const iter = __ITER + 1;
  const vu = __VU;
  const basePlayer = ((vu * 50 + iter * 5) % 9990) + 1;
  const participants = [];
  for (let i = 0; i < 6; i++) {
    participants.push({
      playerId: deterministicPlayerUuid(basePlayer + i),
      kills: (iter + i * 3) % 25,
      deaths: (iter + i) % 12,
      assists: (iter + i * 2) % 15,
      scoreDelta: 50 + ((iter * 17 + i * 31) % 450),
      won: i < 3,
    });
  }

  const payload = JSON.stringify({
    gameId: GAMES[iter % GAMES.length],
    region: REGIONS[iter % REGIONS.length],
    seasonId: '2026-S1',
    externalMatchId: `seed-vu${vu}-iter${iter}-${Date.now()}`,
    completedAt: new Date().toISOString(),
    participants,
  });

  const res = http.post(`${GATEWAY}/api/v1/matches/complete`, payload, {
    headers: {
      'Content-Type': 'application/json',
      'X-Api-Key': API_KEY,
    },
  });
  check(res, { 'seed match accepted (201/200)': (r) => r.status === 201 || r.status === 200 });
}
