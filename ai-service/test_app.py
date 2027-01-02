"""
Unit tests for Flask Microservice app.py.
"""

import unittest
from unittest.mock import patch
import os
os.environ.setdefault("AI_SERVICE_ALLOW_INSECURE_LOCAL", "1")  # route tests run as local dev (loopback client)
from app import app


class TestFlaskAiApp(unittest.TestCase):

    def setUp(self):
        self.client = app.test_client()

    def test_health_names_the_running_commit(self):
        with patch.dict(os.environ, {"RENDER_GIT_COMMIT": "abc123"}):
            self.assertEqual(self.client.get("/health").get_json()["commit"], "abc123")

    def test_health_check(self):
        response = self.client.get("/health")
        self.assertEqual(response.status_code, 200)
        data = response.get_json()
        self.assertEqual(data.get("status"), "UP")
        self.assertEqual(data.get("service"), "myslate-k3-ai")

    def test_retired_lecture_and_instructor_routes_are_gone(self):
        for path in ("/synthesize", "/assistant", "/search/semantic", "/instructor/suggest-questions"):
            self.assertEqual(self.client.post(path, json={}).status_code, 404, path)


if __name__ == "__main__":
    unittest.main()
