# MySlate Performance Benchmarking & Load Testing Suite

This directory contains executable load testing and latency percentile benchmarking scripts for the MySlate Spring Boot REST API.

---

## 📁 Available Benchmarks

| File | Purpose | Engine | Requirements |
| :--- | :--- | :--- | :--- |
| [`benchmark-runner.py`](file:///d:/Project/MySlate/benchmarks/benchmark-runner.py) | Measures P50, P90, P95, P99 latency percentiles & throughput | Python 3 `ThreadPoolExecutor` | Zero external dependencies (Standard library) |
| [`hikaricp-stress-simulator.py`](file:///d:/Project/MySlate/benchmarks/hikaricp-stress-simulator.py) | Floods database-backed routes to test connection pool saturation | Python 3 | Zero external dependencies |
| [`k6-load-test.js`](file:///d:/Project/MySlate/benchmarks/k6-load-test.js) | Full multi-stage virtual user load ramping | k6 Engine | [k6 CLI](https://k6.io) (`winget install k6`) |

---

## 🚀 How to Run the Benchmarks

### 1. Ensure the Backend is Running
In one terminal window, start the Spring Boot application:
```bash
cd backend
mvn spring-boot:run
```

---

### 2. Run Latency Percentiles Benchmark (P50, P90, P95, P99)
Run the Python benchmark runner:
```bash
python benchmarks/benchmark-runner.py --concurrency 20 --requests 100
```

#### Sample Output:
```text
=================================================================
 📊 BENCHMARK RESULTS: /api/courses?page=0&size=10
=================================================================
 Total Requests Completed: 100
 Total Elapsed Time:       1.42 s
 Throughput:               70.42 requests/sec
 Error Rate:               0.00% (0 failed)
-----------------------------------------------------------------
 ⏱️  LATENCY PERCENTILES (Round-Trip)
-----------------------------------------------------------------
 Min:                         12.40 ms
 Mean (Average):              18.35 ms
 P50 (Median):                16.20 ms
 P90:                         25.10 ms
 P95 (SLO Target):            31.40 ms ✅ [PASS]
 P99 (Tail Latency):          68.80 ms ✅ [PASS]
 Max:                         72.10 ms
=================================================================
```

---

### 3. Run HikariCP Saturation & Connection Pool Stress Test
Simulate heavy concurrent load competing for database connections:
```bash
python benchmarks/hikaricp-stress-simulator.py --concurrency 40 --requests 200
```
This test reveals:
* Whether threads queue up safely in HikariCP.
* If any requests hit `SQLTransientConnectionException` (pool acquisition timeout).
* The P95 / P99 latency penalty incurred under pool saturation.

---

### 4. Run k6 Load Ramp Test (Optional)
If k6 is installed:
```bash
k6 run benchmarks/k6-load-test.js
```
Ramps from 20 to 100 virtual users and verifies that `http_req_duration p(95) < 150ms`.

