# MySlate Benchmark Report

**Run date:** 2026-11-09 (about 22:04–22:09 IST)
**Branch:** `pranamya`
**Machine:** Windows 11, Python 3.13.2, k6 v2.3.0, Java 21, Maven 3.9.9
**Target:** Spring Boot backend started with `mvn spring-boot:run` on `http://localhost:8080`, using the local live config against **Neon Serverless PostgreSQL** (a remote database).

## 1. Summary

| Suite | Result | Headline |
| :--- | :--- | :--- |
| `benchmark-runner.py` (20 concurrent, 100 req/endpoint) | All requests returned 200. **P95 SLO (150 ms) failed on all 3 endpoints.** | P95 was 1.4–6.5 s |
| `hikaricp-stress-simulator.py` (40 concurrent, 200 req) | **180 of 200 requests failed** (client-side 8 s timeout). | Only 20 requests returned 200 |
| `k6-load-test.js` (ramp to 100 VUs, 2m20s) | **Thresholds crossed (exit code 99).** | p95 = 13.09 s, error rate 0.00% |

**The API is functionally correct but far slower than the project's SLOs.** Every request returned a valid response, except the stress test, where the client's own timeout fired. Latency is 10–100x over target, even at moderate concurrency.

## 2. Latency percentiles (`benchmark-runner.py`)

`python benchmarks/benchmark-runner.py --concurrency 20 --requests 100`

| Endpoint | Throughput | Min | Mean | P50 | P90 | P95 | P99 | Max | Errors |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `/api/courses?page=0&size=10` | 3.32 req/s | 3305 ms | 5582 ms | 5582 ms | 6460 ms | 6484 ms | 6580 ms | 6580 ms | 0% |
| `/api/courses?search=Java` | 14.92 req/s | 712 ms | 1259 ms | 1304 ms | 1346 ms | 1431 ms | 1451 ms | 1451 ms | 0% |
| `/api/courses/1` | 14.56 req/s | 627 ms | 1245 ms | 1298 ms | 1374 ms | 1428 ms | 1468 ms | 1468 ms | 0% |

SLO targets are P95 < 150 ms and P99 < 300 ms. All three endpoints are marked SLOW.

![Course list](screenshots/01-api-courses-list.png)
![Course search](screenshots/02-api-courses-search.png)
![Course detail](screenshots/03-api-course-detail.png)
![Latency chart](screenshots/06-chart-latency-percentiles.png)

## 3. HikariCP saturation (`hikaricp-stress-simulator.py`)

`python benchmarks/hikaricp-stress-simulator.py --concurrency 40 --requests 200`
Target: `/api/courses?page=0&size=20`

| Metric | Value |
| :--- | ---: |
| Wall clock | 40.33 s |
| Throughput | 4.96 req/s |
| 200 OK | 20 |
| "Pool timeouts / errors" | 180 |
| P50 / P90 / P95 / P99 | 8014 / 8049 / 8054 / 8235 ms |

**How to read this:** the P50 of about 8.0 s is the script's hard-coded 8 s client timeout (`urlopen(timeout=8)`). The script labels any `URLError`, including a client read timeout, as status 504. The backend log has **no** `SQLTransientConnectionException` or "connection not available" entries, so the failures are the server being too slow to answer within 8 s. The script's "pool exhausted" warning is not confirmed by server-side evidence.

![HikariCP](screenshots/04-hikaricp-stress.png)

## 4. k6 load ramp (`k6-load-test.js`)

`k6 run --summary-export ... benchmarks/k6-load-test.js`. Stages: 0→20 VUs (30 s), →50 (1 min), →100 (30 s), →0 (20 s).

| Metric | Value |
| :--- | ---: |
| Requests | 999 (6.55 req/s) |
| Failed requests | 0.00% (PASS) |
| `http_req_duration` avg / med | 6.47 s / 5.56 s |
| p90 / p95 / p99 | 12.47 s / 13.09 s / 14.74 s (thresholds 100 / 150 / 300 ms, all FAIL) |
| max | 19.31 s |
| Checks | 60% passed. All status checks passed; all 666 latency checks failed. |
| Iterations | 332 (avg iteration 21.4 s) |

![k6](screenshots/05-k6-summary.png)
![k6 chart](screenshots/07-chart-k6-duration.png)

## 5. Observations and likely causes

These are hypotheses from the logs and config. I did not profile the app.

1. **N+1 queries on the catalog.** The backend log shows a per-course `select ... from reviews where course_id=?` and `select count(...) from lectures where course_id=?`. The slowest endpoint, the course list, is the one that fans out over many courses.
2. **Remote database round-trips.** Each query goes to Neon over the internet, so N+1 multiplies network latency. Neon cold starts may also have inflated the first endpoint (the course list ran first, with a 3.3 s minimum).
3. **SQL logging was not the cause.** The live config printed every Hibernate statement in this first run (about 206k log lines). I re-ran the baseline with logging off and got the same latencies (see `baseline-sqloff/`), so the cost is the number of database round trips, not logging.
4. **Hikari pool settings are not set in the example config.** There are no Hikari overrides, so the default maximum pool size of 10 likely applies. With 20–100 concurrent clients and slow queries, requests queue.
5. **Single-machine test.** The load generator, backend and browser share one laptop and talk to a remote DB. Treat the numbers as relative, not absolute.

**Suggested next steps:** fix the N+1s with a fetch join or aggregate queries (JPQL `@Query`), turn off `show-sql`, add caching for the public catalog, re-run after each change, and consider a nearer Neon region or a local Postgres for benchmarking.

## 6. Artifacts

| File | Contents |
| :--- | :--- |
| `logs/benchmark-runner.log` | Raw output of the percentile benchmark |
| `logs/hikaricp-stress.log` | Raw output of the HikariCP stress test |
| `logs/k6-load-test.log`, `logs/k6-summary.json` | Raw k6 console output and JSON summary |
| `logs/backend-startup.log` | Full backend console output (startup plus all SQL) |
| `screenshots/*.png` | Images of the real tool output, rendered from the saved logs, plus two charts. **They are not live desktop screen captures.** |

## 7. Notes on how the run went

- The backend was started for this run and stopped afterwards (port 8080 is free again).
- Nothing was committed or staged. `benchmarks/results/` is new and untracked.
- The pre-existing uncommitted edits to the benchmark scripts and docs in `git status` were left as they were.
