import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, EVENT_SLUG, QUANTITY, buyer, headers, pace, uniqueId } from './lib.js';

const targetVus = Number(__ENV.TARGET_VUS || 10);

export const options = {
  scenarios: {
    checkout: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: __ENV.RAMP_UP || '30s', target: targetVus },
        { duration: __ENV.HOLD || '1m', target: targetVus },
        { duration: __ENV.RAMP_DOWN || '10s', target: 0 },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    checks: ['rate>0.99'],
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<800'],
  },
};

export function setup() {
  const response = http.get(`${BASE_URL}/public/events/${EVENT_SLUG}`);
  const available = check(response, {
    'event is published and readable': (result) => result.status === 200,
  });
  if (!available) {
    throw new Error(
      `event '${EVENT_SLUG}' is not readable (HTTP ${response.status}); seed it first`,
    );
  }
  const event = response.json();
  return { title: event.title, lots: (event.lots || []).length };
}

export default function () {
  const seed = __VU * 1000003 + __ITER + 1;
  const payload = JSON.stringify({ quantity: QUANTITY, buyer: buyer(seed) });

  const response = http.post(
    `${BASE_URL}/public/events/${EVENT_SLUG}/orders`,
    payload,
    {
      headers: headers({ 'Idempotency-Key': uniqueId() }),
      tags: { name: 'POST /public/events/{slug}/orders' },
    },
  );

  check(response, {
    'order accepted (200/201)': (result) => result.status === 201 || result.status === 200,
    'pix payload returned': (result) => {
      try {
        const body = result.json();
        return Boolean(body && body.accessToken && body.pix && body.pix.copyPaste);
      } catch (error) {
        return false;
      }
    },
    'no server error': (result) => result.status < 500,
  });

  pace();
}
