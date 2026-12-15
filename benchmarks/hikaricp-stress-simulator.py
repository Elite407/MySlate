#!/usr/bin/env python3
"""
MySlate HikariCP Connection Pool Saturation & Stress Simulator
Simulates concurrent user load to detect:
1. HikariCP connection acquisition wait times
2. Connection pool exhaustion & timeouts
3. Latency cliff when concurrency exceeds maximum-pool-size

Usage:
    python benchmarks/hikaricp-stress-simulator.py --concurrency 30 --requests 150
"""

import sys
import time
import argparse
import urllib.request
import urllib.error
from concurrent.futures import ThreadPoolExecutor, as_completed

def run_stress_test(base_url, concurrency, total_requests):
    url = f"{base_url}/api/courses?page=0&size=20"
    print("\n=======================================================")
    print(" 🌊 HikariCP Connection Pool Saturation Test")
    print(f" Target Endpoint: {url}")
    print(f" Simulating {concurrency} concurrent threads hitting DB pool...")
    print("=======================================================\n")

    latencies = []
    timeouts = 0
    success = 0
    failures = 0

    def hit_database(req_id):
        start = time.perf_counter()
        status = 0
        try:
            req = urllib.request.Request(url, headers={"User-Agent": f"Hikari-Stress-{req_id}"})
            with urllib.request.urlopen(req, timeout=8) as response:
                status = response.getcode()
                response.read()
        except urllib.error.HTTPError as e:
            status = e.code
        except urllib.error.URLError as e:
            status = 504  # Timeout / dropped
        except Exception:
            status = 500

        duration_ms = (time.perf_counter() - start) * 1000.0
        return status, duration_ms

    start_time = time.perf_counter()

    with ThreadPoolExecutor(max_workers=concurrency) as executor:
        futures = [executor.submit(hit_database, i) for i in range(total_requests)]
        for f in as_completed(futures):
            status, duration = f.result()
            latencies.append(duration)
            if status == 200:
                success += 1
            elif status in [500, 503, 504]:
                timeouts += 1
            else:
                failures += 1

    total_time = time.perf_counter() - start_time
    latencies.sort()
    count = len(latencies)

    def p(pct):
        return latencies[min(int((pct / 100.0) * count), count - 1)]

    print("📊 SATURATION STRESS RESULTS:")
    print(f" Total Requests:          {count}")
    print(f" Wall Clock Time:         {total_time:.2f} s")
    print(f" Achieved Throughput:     {count / total_time:.2f} req/sec")
    print(f" Successful (200 OK):     {success}")
    print(f" Pool Timeouts / Errors:  {timeouts + failures}")
    print("-" * 55)
    print(" ⏱️  CONNECTION LATENCY BREAKDOWN")
    print(f" P50 (Normal Load):       {p(50):.2f} ms")
    print(f" P90 (Queue Pressure):    {p(90):.2f} ms")
    print(f" P95 (Tail Saturation):   {p(95):.2f} ms")
    print(f" P99 (Worst Case Wait):   {p(99):.2f} ms")
    print(f" Max Latency:             {latencies[-1]:.2f} ms")
    print("-" * 55)

    if timeouts > 0:
        print("⚠️  WARNING: Connection pool exhausted! Threads waited longer than connection-timeout.")
        print("   Recommendation: Review spring.datasource.hikari.maximum-pool-size and connection-timeout.")
    else:
        print("✅ SUCCESS: HikariCP handled all concurrent threads without pool acquisition failure.")

def main():
    parser = argparse.ArgumentParser(description="HikariCP Saturation Simulator")
    parser.add_argument("--url", default="http://localhost:8080", help="Base URL")
    parser.add_argument("--concurrency", type=int, default=30, help="Concurrent workers")
    parser.add_argument("--requests", type=int, default=150, help="Total requests")
    args = parser.parse_args()

    run_stress_test(args.url, args.concurrency, args.requests)

if __name__ == "__main__":
    main()

