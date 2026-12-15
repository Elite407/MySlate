# 02. REST API Response Time & Latency Benchmarking (P50, P90, P95, P99)

**System:** MySlate REST API Performance & Service Level Objectives (SLOs)  
**Target:** Spring Boot 3.3.4 (Java 21) REST Endpoints + Neon Serverless PostgreSQL  
**Category:** Performance Engineering & Latency Distribution

---

## 1. Why Percentiles (P90, P95, P99) Matter vs. Averages

In production web applications, **arithmetic mean (average) latency is actively misleading**. A single outlier (e.g. an SSL handshake, a Neon cold-start, or a database connection pool wait) gets mathematically diluted across thousands of fast requests.

### The Problem with Averages:
* If 99 requests take **10ms** and 1 request takes **1,000ms**, the average is **19.9ms**. The average makes the system appear fast, while 1% of users suffer a 1-second delay.
* For an e-learning platform where a student dashboard makes 8 concurrent API calls (profile, enrolled courses, notifications, bookmarks, streak calendar, recent lectures), the probability that a student experiences at least one P99 slow request is:
  $$\text{Probability} = 1 - (0.99)^8 \approx 7.7\%$$
  Nearly 1 in every 13 page views will experience tail latency!

```mermaid
xychart-beta
    title "Latency Distribution vs Percentiles (ms)"
    x-axis ["P50 (Median)", "P75", "P90", "P95", "P99", "P99.9"]
    y-axis "Response Time (ms)" 0 --> 600
    bar [28, 45, 82, 135, 290, 580]
```

---

## 2. Percentile Definitions & Mathematical Meaning

| Percentile | Name | Real-World Meaning | Engineering Target |
| :--- | :--- | :--- | :--- |
| **P50** | **Median** | 50% of requests are faster than this. Represents the typical user experience under normal conditions. | `< 30ms` (Read), `< 60ms` (Write) |
| **P90** | **90th Percentile** | 90% of requests complete within this threshold. Shows performance during moderate traffic spikes. | `< 75ms` (Read), `< 120ms` (Write) |
| **P95** | **95th Percentile** | The standard industry Service Level Objective (SLO). Excludes only the worst 5% outliers. | `< 120ms` (Read), `< 200ms` (Write) |
| **P99** | **Tail Latency** | The 1-in-100 request. Captures GC pauses, connection acquisition waits, and cold cache hits. | `< 250ms` (Read), `< 450ms` (Write) |
| **P99.9**| **Extreme Tail** | Microservice cascading slowdowns and cold Neon serverless database wakeups. | `< 1000ms` |

---

## 3. MySlate Service Level Objectives (SLOs) Matrix

These are the performance targets set for each endpoint category under standard concurrent load (50 concurrent users):

| Endpoint Route | HTTP Method | Expected Traffic | Target P50 | Target P95 | Target P99 | Max Error Rate |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `/api/courses` (Public Catalog) | `GET` | Very High | `< 25ms` | `< 80ms` | `< 150ms` | `< 0.01%` |
| `/api/courses/{id}` (Course Details) | `GET` | High | `< 30ms` | `< 95ms` | `< 180ms` | `< 0.01%` |
| `/api/auth/login` (BCrypt + JWT) | `POST` | Medium | `< 80ms`* | `< 150ms` | `< 280ms` | `< 0.05%` |
| `/api/student/my-courses` | `GET` | High | `< 35ms` | `< 110ms` | `< 220ms` | `< 0.01%` |
| `/api/courses/{id}/enroll` | `POST` | Medium | `< 45ms` | `< 140ms` | `< 300ms` | `< 0.01%` |
| `/api/courses/{id}/lectures/{lid}/complete` | `POST` | High | `< 30ms` | `< 90ms` | `< 190ms` | `< 0.01%` |
| `/api/admin/users` (Paginated Audit) | `GET` | Low | `< 50ms` | `< 160ms` | `< 350ms` | `< 0.01%` |

*\* Note: BCrypt hashing is intentionally CPU-intensive (work factor 10 takes ~70-90ms of CPU time) to defend against brute-force attacks.*

---

## 4. How to Measure P90 / P95 / P99 in MySlate

### A. Spring Boot Actuator & Micrometer Timers
With `spring-boot-starter-actuator` and Micrometer, Spring Boot automatically measures every `@RestController` call with a `Timer`:

```properties
# Expose metrics endpoint
management.endpoints.web.exposure.include=health,info,metrics,prometheus
management.endpoint.metrics.enabled=true

# Publish percentile histograms for P50, P90, P95, P99
management.metrics.distribution.percentiles.http.server.requests=0.5,0.9,0.95,0.99
management.metrics.distribution.percentiles-histogram.http.server.requests=true
management.metrics.distribution.sla.http.server.requests=100ms,250ms,500ms
```

To view live latency percentiles directly:
```bash
curl http://localhost:8080/actuator/metrics/http.server.requests?tag=uri:/api/courses
```

### B. Executing the Load Benchmark
Use the provided benchmark suite in [`benchmarks/`](file:///d:/Project/MySlate/benchmarks):
1. **k6 Scenario:** Run `k6 run benchmarks/k6-load-test.js` to simulate 100 concurrent virtual users ramping up over 2 minutes.
2. **Python Runner:** Run `python benchmarks/benchmark-runner.py` for an instant zero-dependency latency histogram.

