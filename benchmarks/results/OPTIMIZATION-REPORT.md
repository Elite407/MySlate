# MySlate: Performance Optimization Report (before vs after)

**Dates:** 2026-11-09 (baseline) and 2026-11-10 (optimizations). **Branch:** `pranamya`.
**Environment:** one Windows laptop running the load generators and the Spring Boot backend, talking to **Neon Serverless PostgreSQL over the internet**. The same three benchmarks were run unchanged at every stage: `benchmark-runner.py --concurrency 20 --requests 100`, `hikaricp-stress-simulator.py --concurrency 40 --requests 200`, and `k6-load-test.js` (ramp to 100 virtual users, 2m20s). All stages ran with Hibernate SQL logging off.

## 1. Headline results

| Metric | Before | After | Change |
| :--- | ---: | ---: | :--- |
| `/api/courses` P50 / P95 | 6,556 ms / 7,742 ms | 22 ms / 118 ms | about 300x faster at P50, 66x at P95 |
| `/api/courses?search=Java` P50 / P95 | 1,443 ms / 1,746 ms | 16 ms / 29 ms | about 90x at P50, 60x at P95 |
| `/api/courses/1` P50 / P95 | 1,480 ms / 1,659 ms | 18 ms / 628 ms (cold cache, see note) | 82x at P50 |
| Throughput (course list) | 2.9 req/s | 290 req/s | about 100x |
| Throughput (search) | 13.2 req/s | 1,043 req/s | about 79x |
| Stress test (40 clients), requests answered | 20 of 200 | 200 of 200 | 0 failures |
| Stress test P95 | 8,027 ms (client timeout) | 49 ms | |
| k6 median / p95 / p99 | 6,178 ms / 13,023 ms / 15,550 ms | 2.3 ms / 6.5 ms / 495 ms | p95: about 2,000x |
| k6 total requests served in the same 2m20s | 963 | 8,379 | 8.7x |
| k6 p90 and p95 thresholds (100 ms / 150 ms) | fail | **pass** | |
| k6 p99 threshold (300 ms) | fail | still fails (495 ms) | |

## 2. What was wrong and what I changed

**Diagnosis.** The catalog endpoints did many sequential database round trips per request. For every course in the list it ran five queries (lecture count, average rating, a full review list fetched only to count it, enrolled, bookmarked), plus a lazy-load query per instructor. It also loaded all courses with `findAll()` and filtered in Java. With the database on a remote server (about 150–250 ms per round trip), each request cost seconds. I first confirmed that Hibernate SQL logging was not the cause: re-running with it off gave the same numbers.

**Changes (all under `backend/`):**

1. **Batched queries (no N+1).** New grouped JPQL queries in `LectureRepository`, `ReviewRepository`, `EnrollmentRepository`, `BookmarkRepository`, and `CourseRepository` (`JOIN FETCH` for the instructor). The list now needs 3 queries in total, not 5 per course. Published-only filtering moved into the database.
2. **In-memory cache for the public catalog.** New `CatalogSnapshotProvider` (cached, immutable records), `CacheConfig` (Caffeine, default 30 s TTL, configurable via `app.cache.catalog-ttl-seconds`, `0` disables it), and `spring-boot-starter-cache` plus `caffeine` in `pom.xml`. Per-user data (enrolled, bookmarked, access to video content) is still computed per request, so access control is unchanged.
3. **Explicit cache invalidation.** `@CacheEvict` on the methods that change public data: course create/update/status/approve/reject/unpublish/delete, lecture create/update/delete/reorder, user delete, and review creation.
4. **Stampede protection.** `@Cacheable(sync = true)`, so concurrent requests on an empty or expired entry wait for one database load.
5. **Tests.** The existing catalog service tests were updated for the new queries, and 4 new tests cover the cache (hit, per-id caching, not-found not cached, TTL 0 disables). `mvn test -B`: **566 tests, 0 failures**.

## 3. Contribution of each step

| Stage | List P50 / P95 | Search P95 | Stress OK | k6 p95 |
| :--- | ---: | ---: | ---: | ---: |
| Before | 6,556 / 7,742 ms | 1,746 ms | 20 / 200 | 13.0 s |
| 1. Batched queries only | 882 / 1,138 ms | 1,026 ms | 200 / 200 | 7.2 s |
| 2. + cache | 20 / 328 ms | 20 ms | 200 / 200 | 4.8 ms |
| 3. + cache `sync` (final) | 22 / 118 ms | 29 ms | 200 / 200 | 6.5 ms |

Query batching alone removed the failures and made things 7–50x faster, but it can't get below one database round trip (about 0.5 s here). Meeting the 150 ms SLO needed the cache.

## 4. Honest caveats (read before quoting numbers)

- **Cold vs warm cache.** `/api/courses/1` P95 reads 628 ms in the final run but 22 ms in the previous run. That is not a regression. In the final run the cache for course 1 was empty when the test began, so the first 20 concurrent requests all waited for one ~0.6 s database load. In the earlier run I had made two manual requests first, which warmed it. Cache-miss cost is therefore about 0.5–0.7 s; the other 80% of requests were fast.
- **Expiry spikes.** Every 30 s the entries expire and one request wave pays the miss cost. This is why k6 p99 (495 ms) still fails its 300 ms threshold and the max is 1.2 s. Median and p95 are excellent.
- **Staleness.** Cached data can be up to 30 s old for changes that are not explicitly evicted (for example an instructor changing their display name). Explicit eviction covers course, lecture, review, and user-delete changes. Eviction runs when the method returns, slightly before the transaction commits, so a very unlucky concurrent read could re-cache old data until the TTL expires.
- **Single-machine test against a remote database.** Absolute numbers are indicative. The load generator shares the laptop with the backend, and Neon latency varies by time of day.
- **The stress script's labels.** It counts client-side timeouts as "pool timeouts". The server log showed no pool errors in the baseline, so the original failures were slow responses, not true pool exhaustion.
- **Earlier report correction.** `BENCHMARK-REPORT.md` (the first run) said SQL logging likely skewed the results. I tested that and it did not, so I corrected that section.

## 5. Suggested resume wording (all numbers from the runs above)

> Cut p95 latency of the public course-catalog API from 7.7 s to 118 ms (about 65x) and raised throughput from 3 to 290 req/s by eliminating N+1 queries (batched grouped JPQL) and adding a Caffeine cache with explicit invalidation; stress test went from 20/200 to 200/200 successful requests. Verified with k6, a Python percentile harness, and 566 unit tests.

Reasonable shorter version: "Reduced k6 p95 latency from 13 s to 6.5 ms under a 100-virtual-user ramp." Stating the test setup is fine. Don't claim p99 passed, and mention the database is remote.

## 6. Artifacts

| Path | Contents |
| :--- | :--- |
| `baseline-sqloff/`, `after-queries/`, `after-cache-nosync/`, `final/` | Raw logs (runner, stress, k6 console and JSON, backend log) for each stage |
| `logs/` | First baseline run (2026-11-09, SQL logging on) |
| `comparison-data.json` | Parsed numbers behind the charts |
| `mvn-test-after.log` | Backend test run after the changes (566 passed) |
| `screenshots/08-10-compare-*.png` | Before/after charts |
| `screenshots/11-15-final-*.png` | Rendered images of the final run's terminal output (not live screen captures) |
| `screenshots/01-07-*.png` | Original baseline screenshots and charts |

## 7. Configuration notes

- No change to the live `application.properties` was needed or made. The cache defaults work without any property. To disable caching for comparison runs: `APP_CACHE_CATALOG_TTL_SECONDS=0`. To change the TTL: `app.cache.catalog-ttl-seconds=60` (also add it to `application.properties.example` if you want it documented).
- Set `spring.jpa.show-sql=false` in your live `application.properties` (the example file already has it).
- Nothing was committed or staged.
