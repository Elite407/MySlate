import http from 'k6/http';
import { check, sleep } from 'k6';

// ==============================================================================
// MySlate k6 REST API Performance & Latency Benchmark
// ==============================================================================
// Measures: P50, P90, P95, P99 latency, RPS (requests/sec), and error rate.
//
// Usage:
//   1. Install k6 (https://k6.io): winget install k6 / brew install k6
//   2. Run: k6 run benchmarks/k6-load-test.js
//   3. With custom targets:
//      k6 run -e BASE_URL=http://localhost:8080 benchmarks/k6-load-test.js
// ==============================================================================

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  stages: [
    { duration: '30s', target: 20 },  // Ramp-up to 20 virtual users
    { duration: '1m', target: 50 },   // Sustained load with 50 users (pool pressure)
    { duration: '30s', target: 100 }, // Peak spike testing with 100 concurrent users
    { duration: '20s', target: 0 },   // Ramp-down
  ],
  thresholds: {
    // 95% of requests must complete below 150ms
    http_req_duration: ['p(90)<100', 'p(95)<150', 'p(99)<300'],
    // Error rate must be under 1%
    http_req_failed: ['rate<0.01'],
  },
};

export default function () {
  // 1. Benchmark Public Course Catalog
  let catalogRes = http.get(`${BASE_URL}/api/courses?page=0&size=10`);
  check(catalogRes, {
    'catalog status is 200': (r) => r.status === 200,
    'catalog latency < 150ms': (r) => r.timings.duration < 150,
  });

  sleep(0.5);

  // 2. Benchmark Single Course Details (loads syllabus & lectures)
  let courseDetailRes = http.get(`${BASE_URL}/api/courses/1`);
  check(courseDetailRes, {
    'course detail status is 200 or 404': (r) => r.status === 200 || r.status === 404,
    'detail latency < 200ms': (r) => r.timings.duration < 200,
  });

  sleep(0.5);

  // 3. Benchmark Public Course Search
  let searchRes = http.get(`${BASE_URL}/api/courses?search=Java&category=Programming`);
  check(searchRes, {
    'search status is 200': (r) => r.status === 200,
  });

  sleep(1);
}

