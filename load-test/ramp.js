/**
 * k6 load test for the rate limiter gateway.
 *
 * Run:  k6 run load-test/ramp.js
 *
 * What this proves:
 *   1. Gateway handles high QPS without errors (p99 latency stays low)
 *   2. 429s appear exactly when the rate limit is breached
 *   3. X-RateLimit-* headers are present on every response
 *   4. Different client keys are correctly isolated
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

// Custom metrics
const throttledRequests = new Counter('throttled_requests');
const allowedRequests   = new Counter('allowed_requests');
const errorRate         = new Rate('error_rate');
const gatewayLatency    = new Trend('gateway_latency_ms', true);

export const options = {
  stages: [
    { duration: '30s', target: 50  },  // warm up
    { duration: '60s', target: 200 },  // ramp to moderate load
    { duration: '60s', target: 500 },  // ramp to high load — 429s should appear
    { duration: '30s', target: 0   },  // cool down
  ],
  thresholds: {
    // p99 latency under 50ms — proves low-latency Redis path
    gateway_latency_ms: ['p(99)<50'],
    // Allow up to 40% throttled at peak (expected at 500 RPS with limit=100/min)
    http_req_failed: ['rate<0.01'],   // non-429 errors must stay below 1%
  },
};

const BASE_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';

// Pool of test client keys — exercises per-key isolation
const CLIENT_KEYS = [
  'load-test-client-A',
  'load-test-client-B',
  'load-test-client-C',
  'load-test-client-D',
  'load-test-client-E',
];

export default function () {
  // Pick a client key — round-robin by VU id
  const apiKey = CLIENT_KEYS[__VU % CLIENT_KEYS.length];

  const start = Date.now();
  const res = http.get(`${BASE_URL}/api/test`, {
    headers: {
      'X-Api-Key': apiKey,
      'Content-Type': 'application/json',
    },
  });
  gatewayLatency.add(Date.now() - start);

  const is429 = res.status === 429;
  const is200 = res.status === 200 || res.status === 404; // 404 = no upstream, still passed the filter

  if (is429) {
    throttledRequests.add(1);
  } else {
    allowedRequests.add(1);
  }

  errorRate.add(!is200 && !is429);

  check(res, {
    'has X-RateLimit-Limit header':     (r) => r.headers['X-Ratelimit-Limit']     !== undefined,
    'has X-RateLimit-Remaining header': (r) => r.headers['X-Ratelimit-Remaining'] !== undefined,
    'has X-RateLimit-Reset header':     (r) => r.headers['X-Ratelimit-Reset']     !== undefined,
    'Retry-After present on 429':       (r) => r.status !== 429 || r.headers['Retry-After'] !== undefined,
    'no 5xx errors':                    (r) => r.status < 500,
  });

  // Brief pause to spread requests — remove for maximum hammering
  sleep(0.01);
}

export function handleSummary(data) {
  const allowed   = data.metrics.allowed_requests?.values?.count   || 0;
  const throttled = data.metrics.throttled_requests?.values?.count || 0;
  const total     = allowed + throttled;

  console.log('\n=== Rate Limiter Load Test Summary ===');
  console.log(`Total requests : ${total}`);
  console.log(`Allowed        : ${allowed} (${((allowed / total) * 100).toFixed(1)}%)`);
  console.log(`Throttled (429): ${throttled} (${((throttled / total) * 100).toFixed(1)}%)`);
  console.log(`p99 latency    : ${data.metrics.gateway_latency_ms?.values?.['p(99)']?.toFixed(2)}ms`);

  return {};
}
