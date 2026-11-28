import http from 'k6/http';
import { check } from 'k6';

const GATEWAY = __ENV.GATEWAY_URL || 'http://host.docker.internal:8080';
const GAMES = ['valorant', 'apex', 'fifa'];
const REGIONS = ['APAC', 'EU', 'NA'];

function deterministicPlayerUuid(index) {
  return `00000000-0000-4000-8000-${index.toString(16).padStart(12, '0')}`;
}

export const options = {
  scenarios: {
    warmup: {
      executor: 'constant-arrival-rate',
      rate: 50,
      timeUnit: '1s',
      duration: '15s',
      preAllocatedVUs: 25,
      maxVUs: 80,
    },
    concurrent_leaderboards: {
      executor: 'constant-arrival-rate',
      startTime: '15s',
      rate: Number(__ENV.TARGET_RPS || 200),
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 60,
      maxVUs: 150,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<100', 'p(99)<250'],
  },
};

export default function () {
  const pick = __ITER % 4;
  const game = GAMES[__ITER % GAMES.length];
  let url;
  if (pick === 0) {
    url = `${GATEWAY}/api/v1/leaderboards/${game}/global?top=50`;
  } else if (pick === 1) {
    url = `${GATEWAY}/api/v1/leaderboards/${game}/region/${REGIONS[__ITER % 3]}?top=50`;
  } else if (pick === 2) {
    url = `${GATEWAY}/api/v1/leaderboards/${game}/season/2026-S1?top=50`;
  } else {
    const pid = deterministicPlayerUuid((__ITER % 1000) + 1);
    url = `${GATEWAY}/api/v1/leaderboards/${game}/rank/${pid}`;
  }

  const res = http.get(url);
  check(res, { 'status is 200 or 404': (r) => r.status === 200 || r.status === 404 });
}
