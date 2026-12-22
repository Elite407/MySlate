"""Tests for shared Redis-backed RoutingTelemetry and safe in-memory fallback."""

import unittest

from k3_diagnostics import RoutingTelemetry


class _FakePipeline:
    def __init__(self, store):
        self._store = store
        self._ops = []

    def hincrby(self, key, field, amount):
        self._ops.append((key, field, amount))
        return self

    def execute(self):
        for key, field, amount in self._ops:
            bucket = self._store.setdefault(key, {})
            bucket[field] = int(bucket.get(field, 0)) + amount
        self._ops.clear()


class _FakeRedis:
    def __init__(self):
        self.store = {}

    def pipeline(self):
        return _FakePipeline(self.store)

    def hgetall(self, key):
        return {k: str(v) for k, v in self.store.get(key, {}).items()}


class _BrokenRedis:
    def pipeline(self):
        raise ConnectionError("redis offline")

    def hgetall(self, key):
        raise ConnectionError("redis offline")


class RoutingTelemetryTests(unittest.TestCase):
    def test_aggregates_across_two_workers_sharing_redis(self):
        fake = _FakeRedis()
        worker_a = RoutingTelemetry(redis_client=fake)
        worker_b = RoutingTelemetry(redis_client=fake)

        worker_a.record("TIER_0_DETERMINISTIC")
        worker_a.record("TIER_0_DETERMINISTIC")
        worker_b.record("TIER_0_CACHE")
        worker_b.record("TIER_1_GEMINI")
        worker_a.record("GUARDRAIL_BLOCKED")

        snap = worker_b.snapshot()
        self.assertEqual(snap["backend"], "redis")
        self.assertEqual(snap["totalRequests"], 5)
        self.assertEqual(snap["tier0Deterministic"], 2)
        self.assertEqual(snap["tier0Cache"], 1)
        self.assertEqual(snap["tier1Gemini"], 1)
        self.assertEqual(snap["guardrailBlocked"], 1)
        self.assertEqual(snap["localZeroLlmRatio"], 0.75)

    def test_falls_back_to_memory_when_redis_unavailable(self):
        tel = RoutingTelemetry(redis_client=_BrokenRedis())
        tel.record("TIER_0_DETERMINISTIC")
        tel.record("TIER_1_GEMINI")
        snap = tel.snapshot()
        self.assertEqual(snap["backend"], "memory")
        self.assertEqual(snap["totalRequests"], 2)
        self.assertEqual(snap["tier0Deterministic"], 1)
        self.assertEqual(snap["tier1Gemini"], 1)


if __name__ == "__main__":
    unittest.main()
