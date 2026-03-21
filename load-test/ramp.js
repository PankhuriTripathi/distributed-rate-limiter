/**
 * k6 load test for the rate limiter gateway.
 * Run:  k6 run load-test/ramp.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const throttledRequests = new Counter('throttled_requests');
const allowedRequests   = new Counter('allowed_requests');

export const options = {
  stages: [
    { duration: '30s', target: 50  },
    { duration: '60s', target: 200 },
    { duration: '60s', target: 500 },
    { duration: '30s', target: 0   },
  ],
  thresholds: {
    // Only count 5xx as failures, not 429s (which are expected throttle responses)
    checks: ['rate>0.99'],
  },
};

const BASE_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';

const CLIENT_KEYS = [
  'load-client-A',
  'load-client-B',
  'load-client-C',
  'load-client-D',
  'load-client-E',
];

export default function () {
  const apiKey = CLIENT_KEYS[__VU % CLIENT_KEYS.length];

  const res = http.get(`${BASE_URL}/actuator/health`, {
    headers: { 'X-Api-Key': apiKey },
  });

  if (res.status === 429) throttledRequests.add(1);
  else allowedRequests.add(1);

  check(res, {
    'has X-RateLimit-Limit':     (r) => r.headers['X-Ratelimit-Limit']     !== undefined,
    'has X-RateLimit-Remaining': (r) => r.headers['X-Ratelimit-Remaining'] !== undefined,
    'no 5xx errors':             (r) => r.status < 500,
  });

  sleep(0.01);
}

export function handleSummary(data) {
  const allowed   = data.metrics.allowed_requests?.values?.count || 0;
  const throttled = data.metrics.throttled_requests?.values?.count || 0;
  const total     = allowed + throttled;

  const dur  = data.metrics.http_req_duration?.values;
  const avg  = dur?.avg?.toFixed(2)    ?? 'n/a';
  const p90  = dur?.['p(90)']?.toFixed(2) ?? 'n/a';
  const p95  = dur?.['p(95)']?.toFixed(2) ?? 'n/a';
  const max  = dur?.max?.toFixed(2)    ?? 'n/a';

  console.log('\n=== Rate Limiter Load Test Summary ===');
  console.log(`Total requests : ${total}`);
  console.log(`Allowed        : ${allowed} (${total ? ((allowed/total)*100).toFixed(1) : 0}%)`);
  console.log(`Throttled (429): ${throttled} (${total ? ((throttled/total)*100).toFixed(1) : 0}%)`);
  console.log(`Avg latency    : ${avg}ms`);
  console.log(`p90 latency    : ${p90}ms`);
  console.log(`p95 latency    : ${p95}ms`);
  console.log(`Max latency    : ${max}ms`);

  return {};
}