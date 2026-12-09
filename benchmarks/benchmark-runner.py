#!/usr/bin/env python3
"""
MySlate API Performance & Percentile Benchmark Runner
Measures P50, P90, P95, P99, Throughput (Req/Sec), and Error Rates.
Zero dependencies (uses standard library only: concurrent.futures, urllib, statistics).

Usage:
    python benchmarks/benchmark-runner.py
    python benchmarks/benchmark-runner.py --concurrency 25 --requests 200 --url http://localhost:8080
"""

import sys
import time
import argparse
import statistics
import urllib.request
import urllib.error
from concurrent.futures import ThreadPoolExecutor, as_completed

def benchmark_endpoint(base_url, endpoint, total_requests, concurrency):
    url = f"{base_url}{endpoint}"
    print(f"\n⚡ Benchmarking: {url}")
    print(f"   Settings: Concurrency={concurrency} | Total Requests={total_requests}")
    
    latencies = []
    status_codes = {}
    failed_requests = 0

    def make_request():
        start = time.perf_counter()
        status = 0
        try:
            req = urllib.request.Request(
                url, 
                headers={"User-Agent": "MySlate-Benchmark/1.0", "Accept": "application/json"}
            )
            with urllib.request.urlopen(req, timeout=10) as response:
                status = response.getcode()
                response.read()
        except urllib.error.HTTPError as e:
            status = e.code
        except Exception as e:
            status = 0
        
        duration_ms = (time.perf_counter() - start) * 1000.0
        return status, duration_ms

    overall_start = time.perf_counter()

    with ThreadPoolExecutor(max_workers=concurrency) as executor:
        futures = [executor.submit(make_request) for _ in range(total_requests)]
        for f in as_completed(futures):
            code, duration = f.result()
            latencies.append(duration)
            status_codes[code] = status_codes.get(code, 0) + 1
            if code not in [200, 201, 204]:
                failed_requests += 1

    total_time_seconds = time.perf_counter() - overall_start
    throughput = len(latencies) / total_time_seconds if total_time_seconds > 0 else 0

    latencies.sort()
    count = len(latencies)
    
    def percentile(p):
        if not latencies:
            return 0.0
        idx = int((p / 100.0) * count)
        return latencies[min(idx, count - 1)]

    p50 = percentile(50)
    p75 = percentile(75)
    p90 = percentile(90)
    p95 = percentile(95)
    p99 = percentile(99)
    min_lat = latencies[0] if latencies else 0
    max_lat = latencies[-1] if latencies else 0
    mean_lat = statistics.mean(latencies) if latencies else 0

    # Print Results Table
    print("\n" + "=" * 65)
    print(f" 📊 BENCHMARK RESULTS: {endpoint}")
    print("=" * 65)
    print(f" Total Requests Completed: {count}")
    print(f" Total Elapsed Time:       {total_time_seconds:.2f} s")
    print(f" Throughput:               {throughput:.2f} requests/sec")
    print(f" Error Rate:               {(failed_requests / count) * 100:.2f}% ({failed_requests} failed)")
    print(f" Status Codes:             {dict(status_codes)}")
    print("-" * 65)
    print(" ⏱️  LATENCY PERCENTILES (Round-Trip)")
    print("-" * 65)
    print(f" Min:                      {min_lat:8.2f} ms")
    print(f" Mean (Average):           {mean_lat:8.2f} ms")
    print(f" P50 (Median):             {p50:8.2f} ms")
    print(f" P75:                      {p75:8.2f} ms")
    print(f" P90:                      {p90:8.2f} ms")
    print(f" P95 (SLO Target):         {p95:8.2f} ms {'✅ [PASS]' if p95 < 150 else '⚠️ [SLOW]'}")
    print(f" P99 (Tail Latency):       {p99:8.2f} ms {'✅ [PASS]' if p99 < 300 else '⚠️ [SLOW]'}")
    print(f" Max:                      {max_lat:8.2f} ms")
    print("=" * 65)

def main():
    parser = argparse.ArgumentParser(description="MySlate REST API Percentile Benchmark")
    parser.add_argument("--url", default="http://localhost:8080", help="Base URL of backend")
    parser.add_argument("--concurrency", type=int, default=15, help="Number of concurrent client threads")
    parser.add_argument("--requests", type=int, default=100, help="Total requests per endpoint")
    args = parser.parse_args()

    print("\n=======================================================")
    print(" 🚀 MySlate REST API Percentile & Latency Test Suite")
    print("=======================================================")

    endpoints = [
        "/api/courses?page=0&size=10",
        "/api/courses?search=Java",
        "/api/courses/1"
    ]

    for ep in endpoints:
        try:
            benchmark_endpoint(args.url, ep, args.requests, args.concurrency)
        except Exception as e:
            print(f"❌ Error testing {ep}: {e}")

if __name__ == "__main__":
    main()

