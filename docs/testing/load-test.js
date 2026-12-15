/**
 * OmniBid Backend - k6 Load Test
 *
 * Chạy mặc định (http://localhost:8080):
 *   k6 run docs/testing/load-test.js
 *
 * Ghi đè BASE_URL:
 *   k6 run -e BASE_URL=http://localhost:8080 docs/testing/load-test.js
 */
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  vus: 50,
  duration: '30s',
  thresholds: {
    http_req_duration: ['p(95)<300'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  const res = http.get(`${BASE_URL}/api/v1/auctions?page=0&size=10`, {
    headers: {
      Accept: 'application/json',
    },
    tags: { endpoint: 'GET /api/v1/auctions' },
  });

  check(res, {
    'status is 200': (r) => r.status === 200,
    'response JSON has success=true and data.content array': (r) => {
      try {
        const body = r.json();
        return (
          body !== null &&
          body.success === true &&
          body.data !== null &&
          Array.isArray(body.data.content)
        );
      } catch (_e) {
        return false;
      }
    },
  });

  sleep(1);
}
