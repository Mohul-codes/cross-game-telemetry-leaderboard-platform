import http from 'k6/http';
import { check } from 'k6';

const GATEWAY = __ENV.GATEWAY_URL || 'http://host.docker.internal:8080';

function deterministicPlayerUuid(index) {
  return `00000000-0000-4000-8000-${index.toString(16).padStart(12, '0')}`;
}

export const options = {
  scenarios: {
    stats_reads: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.TARGET_RPS || 120),
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 40,
      maxVUs: 100,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<150'],
  },
};

export function setup() {
  const loginRes = http.post(
    `${GATEWAY}/api/v1/auth/login`,
    JSON.stringify({ usernameOrEmail: 'lt_player_00001', password: 'LoadTestPass123!' }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  check(loginRes, { 'loadtest login succeeded': (r) => r.status === 200 });
  return { token: loginRes.json('accessToken') };
}

export default function (data) {
  const pid = deterministicPlayerUuid((Math.floor(Math.random() * 5000)) + 1);
  const res = http.get(`${GATEWAY}/api/v1/stats/${pid}`, {
    headers: { Authorization: `Bearer ${data.token}` },
  });
  check(res, { 'stats status 200': (r) => r.status === 200 });
}
