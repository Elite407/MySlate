# 03. HikariCP Connection Pool Architecture & Saturation Benchmarking

**Subsystem:** Database Connection Pooling Engine (HikariCP)  
**Target:** Spring Boot 3.3.4 + Neon Serverless PostgreSQL  
**Category:** Connection Management, Saturation Testing & Leak Detection

---

## 1. HikariCP Architecture in Spring Boot

HikariCP is the default, ultra-fast JDBC connection pool in Spring Boot. Rather than establishing an expensive TCP + SSL connection to Neon PostgreSQL for every HTTP request, HikariCP maintains a pool of pre-warmed database connections.

```mermaid
sequenceDiagram
    autonumber
    actor C as Client (50 Concurrent Users)
    participant T as Tomcat Thread Pool (200 Threads)
    participant H as HikariCP Connection Pool (Max: 10 Connections)
    participant DB as Neon Serverless PostgreSQL

    Note over C,T: 50 requests arrive simultaneously
    T->>H: 10 Threads acquire 10 active connections
    H->>DB: Execute SQL queries (5ms - 20ms)
    Note over T,H: Remaining 40 Threads queue up waiting in HikariCP!
    alt Connection returned within connectionTimeout (e.g. 5000ms)
        H-->>T: Queued thread acquires released connection
        T-->>C: 200 OK (Higher latency: wait time + query time)
    else Connection not available within connectionTimeout
        H-->>T: SQLTransientConnectionException: Connection acquisition timed out!
        T-->>C: 500 Internal Server Error
    end
```

---

## 2. Mathematical Pool Sizing Formula

A common misconception is that "more database connections = faster performance." In reality, creating too many connections causes **CPU context switching thrashing** and disk I/O thrashing on PostgreSQL.

PostgreSQL's core formula from the PostgreSQL Performance Wiki is:

$$\text{Optimal Connections} = (\text{CPU Cores} \times 2) + \text{Effective Spindle / SSD Count}$$

* For a 2-vCPU Neon Compute instance:
  $$\text{Optimal Pool Size} = (2 \times 2) + 1 = 5 \text{ to } 10 \text{ connections}$$
* Having **10 finely-tuned connections** serving requests in 5–10ms will yield higher total throughput (requests/sec) than 100 idle connections competing for PostgreSQL lock tables and CPU cache lines.

---

## 3. Neon Serverless PostgreSQL Considerations

Neon operates serverless compute nodes that can **suspend (sleep)** after periods of inactivity to save compute credits.

### Challenges with Default Pool Settings:
1. **Broken Stale Connections:** If Neon pauses compute or terminates idle connections, an untuned HikariCP pool may hold dead TCP sockets, resulting in `EOFException` or `Connection closed` on the next query.
2. **Cold Start SSL Handshake:** Neon requires SSL (`sslmode=require`). Negotiating TLS 1.3 across the internet takes 40–80ms. Keeping connections warm prevents paying this penalty on user requests.

### Recommended Configuration:

```properties
# ==============================================================================
# Production HikariCP Tuning for Neon Serverless PostgreSQL
# ==============================================================================

# Maximum connections in pool (sized to Neon vCPU tier)
spring.datasource.hikari.maximum-pool-size=15

# Minimum idle connections kept ready
spring.datasource.hikari.minimum-idle=5

# Time a thread will wait for a connection before throwing an exception (ms)
# Keep low (5-10s) to fail fast rather than hanging web clients for 30s
spring.datasource.hikari.connection-timeout=5000

# Maximum lifetime of a connection in the pool (ms)
# Must be shorter than Neon's connection timeout (default ~10-15 mins)
spring.datasource.hikari.max-lifetime=600000

# Frequency of keepalive pings to prevent Neon compute nodes from idling out (ms)
spring.datasource.hikari.keepalive-time=60000

# Time a connection can be out of the pool before a suspected leak is logged
# If a query/transaction takes longer than 3 seconds, logs stack trace!
spring.datasource.hikari.leak-detection-threshold=3000

# Fast validation test when handing connection to a thread
spring.datasource.hikari.validation-timeout=3000
spring.datasource.hikari.connection-test-query=SELECT 1
```

---

## 4. How to Stress-Test HikariCP Saturation

### A. Testing Pool Exhaustion
To verify that your application handles database connection saturation gracefully:
1. Temporarily constrain the pool:
   `spring.datasource.hikari.maximum-pool-size=3`
   `spring.datasource.hikari.connection-timeout=2000`
2. Run the concurrent stress simulator:
   ```bash
   python benchmarks/hikaricp-stress-simulator.py --concurrency 30 --requests 300
   ```
3. Observe:
   * **Wait Queue Metrics:** Do threads wait cleanly in line, or does the acquisition timeout trigger?
   * **Graceful Degradation:** When timeouts trigger, does the API return structured JSON errors (`503 Service Unavailable` or `500 with retry-after`) instead of raw stack traces?

### B. Testing for Connection Leaks
A connection leak occurs when a method opens a `@Transactional` block or JDBC connection but fails to commit/close it (e.g. blocking on an external HTTP call while holding a database connection).

When `leak-detection-threshold=3000` is active:
If any method holds a connection for longer than 3 seconds, HikariCP prints an explicit warning with the exact line of code holding the connection:

```text
WARN  com.zaxxer.hikari.pool.ProxyLeakTask - Connection leak detection triggered for connection org.postgresql.jdbc.PgConnection@1a2b3c, stack trace follows
java.lang.Exception: Apparent connection leak detected
    at com.olp.service.CourseCatalogService.getCourseDetail(CourseCatalogService.java:42)
    at com.olp.controller.CourseController.getCourseById(CourseController.java:55)
```

---

## 5. Monitoring HikariCP via Actuator & Prometheus

When `spring-boot-starter-actuator` is active, scrape these metrics at `/actuator/prometheus`:

| Metric Name | Type | Meaning | Alert Threshold |
| :--- | :--- | :--- | :--- |
| `hikaricp_connections_active` | Gauge | Currently executing SQL queries | `> 80% of max-pool-size` |
| `hikaricp_connections_idle` | Gauge | Pre-warmed connections ready for immediate use | `< 2` (indicates high pressure) |
| `hikaricp_connections_pending` | Gauge | Threads blocked waiting for a connection | `> 0 for more than 5s` |
| `hikaricp_connections_timeout_total` | Counter | Total requests that failed with timeout | `> 0` (Requires immediate alert) |
| `hikaricp_connection_acquire_seconds`| Histogram | Time spent waiting to get a connection | `P95 > 50ms` |

