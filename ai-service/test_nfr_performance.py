"""NFR-04: K-3 diagnosis response latency tests (< 5s)."""

import time
import unittest
from unittest.mock import patch
import os
os.environ.setdefault("AI_SERVICE_ALLOW_INSECURE_LOCAL", "1")  # route tests run as local dev (loopback client)
from app import app


class TestAiNfrPerformance(unittest.TestCase):

    def setUp(self):
        self.client = app.test_client()

    def test_nfr04_health_and_diagnosis_respond_under_five_seconds(self):
        start = time.perf_counter()
        health_res = self.client.get("/health")
        self.assertEqual(health_res.status_code, 200)
        self.assertLess(time.perf_counter() - start, 5.0)

        start = time.perf_counter()
        with patch.dict("os.environ", {"AI_MOCK_ONLY": "1"}):
            res = self.client.post("/adaptive/diagnose-mistake", json={
                "questionText": "What is 42 - 18?", "submittedAnswer": "36", "correctAnswer": "24", "ageBand": "6-7"})
        elapsed = time.perf_counter() - start
        self.assertEqual(res.status_code, 200)
        self.assertLess(elapsed, 5.0, f"diagnosis took {elapsed:.2f}s (limit: 5.0s)")


if __name__ == "__main__":
    unittest.main()
