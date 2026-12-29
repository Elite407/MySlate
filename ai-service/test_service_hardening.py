"""
Phase 3.5 Step 0: service hardening.

Covers fail-closed HMAC auth, removal of raw-secret bearer tokens, startup refusal
without a secret, HTTP status preservation, request size limits, and the Gemini
retry budget staying inside the Java read timeout.
"""

import os
import secrets
import time
import unittest
from unittest.mock import patch

os.environ.setdefault("AI_SERVICE_ALLOW_INSECURE_LOCAL", "1")  # route tests run as local dev (loopback client)
from app import app  # noqa: E402
from gemini_rotator import GeminiKeyRotator, MIN_ATTEMPT_MS  # noqa: E402
from guardrails import assert_secure_startup, compute_service_token, verify_service_token  # noqa: E402


_AUTH_ENV_KEYS = ("AI_SERVICE_SECRET", "AI_SERVICE_ALLOW_INSECURE_LOCAL", "AI_SERVICE_REQUIRE_AUTH")


def _auth_env(**values):
    """patch.dict that starts from a clean auth slate (load_dotenv may have populated a local .env)."""
    patcher = patch.dict(os.environ, {})
    patcher.start()
    for key in _AUTH_ENV_KEYS:
        os.environ.pop(key, None)
    os.environ.update({k: v for k, v in values.items()})
    return patcher


class TestFailClosedAuth(unittest.TestCase):

    def setUp(self):
        self.client = app.test_client()

    def test_no_secret_and_no_dev_flag_rejects(self):
        patcher = _auth_env()
        try:
            resp = self.client.get("/metrics/routing")
            self.assertEqual(resp.status_code, 401)
            self.assertEqual(resp.get_json()["reasonCode"], "AI_SERVICE_SECRET_MISSING")
        finally:
            patcher.stop()

    def test_legacy_require_auth_flag_is_irrelevant_now(self):
        # Previously, leaving AI_SERVICE_REQUIRE_AUTH unset opened the service. It no longer matters.
        patcher = _auth_env(AI_SERVICE_REQUIRE_AUTH="")
        try:
            self.assertEqual(self.client.get("/metrics/routing").status_code, 401)
        finally:
            patcher.stop()

    def test_dev_flag_only_opens_loopback(self):
        patcher = _auth_env(AI_SERVICE_ALLOW_INSECURE_LOCAL="true")
        try:
            local = self.client.get("/metrics/routing", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(local.status_code, 200)

            remote = self.client.get("/metrics/routing", environ_base={"REMOTE_ADDR": "10.20.30.40"})
            self.assertEqual(remote.status_code, 401)
        finally:
            patcher.stop()

    def test_unknown_remote_addr_is_not_treated_as_local(self):
        patcher = _auth_env(AI_SERVICE_ALLOW_INSECURE_LOCAL="1")
        try:
            ok, reason = verify_service_token(None, "GET", "/metrics/routing", remote_addr=None)
            self.assertFalse(ok)
            self.assertEqual(reason, "AI_SERVICE_SECRET_MISSING")
        finally:
            patcher.stop()

    def test_raw_secret_bearer_token_rejected(self):
        secret = "step0-shared-secret-abcdef"
        patcher = _auth_env(AI_SERVICE_SECRET=secret)
        try:
            resp = self.client.get("/metrics/routing", headers={"X-AI-Service-Token": secret})
            self.assertEqual(resp.status_code, 401)
            self.assertEqual(resp.get_json()["reasonCode"], "INVALID_TOKEN")
        finally:
            patcher.stop()

    def test_valid_hmac_accepted_and_dev_flag_ignored_when_secret_set(self):
        secret = "step0-shared-secret-abcdef"
        patcher = _auth_env(AI_SERVICE_SECRET=secret, AI_SERVICE_ALLOW_INSECURE_LOCAL="1")
        try:
            # With a secret configured, loopback + dev flag does not bypass the token check.
            self.assertEqual(self.client.get("/metrics/routing").status_code, 401)

            token = compute_service_token(secret, "GET", "/metrics/routing")
            resp = self.client.get("/metrics/routing", headers={"X-AI-Service-Token": token})
            self.assertEqual(resp.status_code, 200)
        finally:
            patcher.stop()

    def test_health_stays_open(self):
        patcher = _auth_env()
        try:
            self.assertEqual(self.client.get("/health").status_code, 200)
        finally:
            patcher.stop()


class TestSecureStartup(unittest.TestCase):

    def test_refuses_to_start_without_secret(self):
        patcher = _auth_env()
        try:
            with self.assertRaises(RuntimeError):
                assert_secure_startup()
        finally:
            patcher.stop()

    def test_starts_with_secret_or_explicit_dev_flag(self):
        for env in ({"AI_SERVICE_SECRET": "x" * 24}, {"AI_SERVICE_ALLOW_INSECURE_LOCAL": "true"}):
            patcher = _auth_env(**env)
            try:
                assert_secure_startup()  # must not raise
            finally:
                patcher.stop()


class TestHttpErrorHandling(unittest.TestCase):

    def setUp(self):
        self.client = app.test_client()

    def test_unknown_route_is_404_not_500(self):
        resp = self.client.get("/definitely-not-a-route")
        self.assertEqual(resp.status_code, 404)

    def test_wrong_method_is_405_not_500(self):
        resp = self.client.get("/adaptive/diagnose-mistake")
        self.assertEqual(resp.status_code, 405)

    def test_oversized_body_is_413(self):
        original = app.config["MAX_CONTENT_LENGTH"]
        app.config["MAX_CONTENT_LENGTH"] = 1024
        try:
            resp = self.client.post(
                "/adaptive/diagnose-mistake",
                json={"questionText": "x" * 4096},
            )
            self.assertEqual(resp.status_code, 413)
        finally:
            app.config["MAX_CONTENT_LENGTH"] = original


class _FakeModels:
    """Records the per-request timeout it was given and simulates a slow failing call."""

    def __init__(self, sleep_s, error):
        self.sleep_s = sleep_s
        self.error = error
        self.timeouts = []

    def generate_content(self, model, contents, config):
        self.timeouts.append(config.http_options.timeout)
        time.sleep(self.sleep_s)
        raise self.error


class _FakeClient:
    def __init__(self, models):
        self.models = models


class TestGeminiBudget(unittest.TestCase):

    def _rotator(self, keys, budget_ms, models):
        rotator = GeminiKeyRotator(api_keys=keys, timeout_ms=budget_ms, retry_delay_s=0.0)
        for key in keys:
            rotator._clients[key] = _FakeClient(models)
        return rotator

    def test_each_attempt_gets_only_the_remaining_budget(self):
        models = _FakeModels(sleep_s=0.4, error=ConnectionError("upstream slow"))
        rotator = self._rotator(["k1", "k2", "k3"], budget_ms=2000, models=models)

        start = time.monotonic()
        with self.assertRaises((TimeoutError, RuntimeError)):
            rotator.generate_content("hi", models=["gemini-2.5-flash"])
        elapsed_ms = (time.monotonic() - start) * 1000

        self.assertGreaterEqual(len(models.timeouts), 2)
        # Timeouts handed to the SDK strictly shrink: no attempt is given a fresh full budget.
        self.assertTrue(all(b < a for a, b in zip(models.timeouts, models.timeouts[1:])), models.timeouts)
        self.assertLessEqual(models.timeouts[0], 2000)
        self.assertTrue(all(t >= MIN_ATTEMPT_MS for t in models.timeouts))
        # Whole call stays inside the budget (small scheduling margin).
        self.assertLess(elapsed_ms, 2000 + 250)

    def test_rejected_key_does_not_abort_rotation(self):
        from google.genai.errors import APIError

        class _Rejecting(_FakeModels):
            def generate_content(self, model, contents, config):
                raise APIError(403, {"error": {"message": "PERMISSION_DENIED: API key invalid", "status": "PERMISSION_DENIED"}})

        class _Ok:
            def generate_content(self, model, contents, config):
                class R:
                    text = "ok-from-good-key"
                return R()

        rotator = GeminiKeyRotator(api_keys=["bad", "good"], timeout_ms=3000, retry_delay_s=0.0)
        rotator._clients["bad"] = _FakeClient(_Rejecting(0, None))
        rotator._clients["good"] = _FakeClient(_Ok())

        self.assertEqual(rotator.generate_content("hi", models=["gemini-2.5-flash"]), "ok-from-good-key")

    def test_clients_are_reused_across_attempts(self):
        rotator = GeminiKeyRotator(api_keys=["k1"], timeout_ms=1000)
        with patch("google.genai.Client") as client_cls:
            rotator._client_for("k1")
            rotator._client_for("k1")
        self.assertEqual(client_cls.call_count, 1)

    def test_generate_content_with_usage_reports_token_metadata(self):
        class _Usage:
            prompt_token_count = 120
            candidates_token_count = 45

        class _WithUsage:
            def generate_content(self, model, contents, config):
                class R:
                    text = "hello"
                    usage_metadata = _Usage()
                return R()

        rotator = GeminiKeyRotator(api_keys=["k1"], timeout_ms=2000, retry_delay_s=0.0)
        rotator._clients["k1"] = _FakeClient(_WithUsage())
        text, usage = rotator.generate_content_with_usage("hi", models=["gemini-2.5-flash"])
        self.assertEqual(text, "hello")
        self.assertEqual(usage["promptTokens"], 120)
        self.assertEqual(usage["completionTokens"], 45)
        self.assertEqual(usage["model"], "gemini-2.5-flash")


class TestPostDeploySmoke(unittest.TestCase):
    """Runs ops/post_deploy_smoke.py against this service, as after a deploy."""

    def test_its_signed_request_is_accepted(self):
        import importlib.util
        from pathlib import Path

        path = Path(__file__).resolve().parents[1] / "ops" / "post_deploy_smoke.py"
        spec = importlib.util.spec_from_file_location("post_deploy_smoke", path)
        smoke = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(smoke)
        client = app.test_client()

        def request(url, method="GET", body=None, headers=None, timeout=30):
            if url.startswith("http://backend"):
                return 200, '{"status":"UP"}'
            reply = client.open(url.removeprefix("http://ai"), method=method, data=body, headers=headers or {})
            return reply.status_code, reply.get_data(as_text=True)

        shared = secrets.token_hex(16)
        patcher = _auth_env(AI_SERVICE_SECRET=shared)
        try:
            with patch.object(smoke, "_req", request), patch("sys.argv", [
                    "smoke", "--backend", "http://backend", "--ai", "http://ai", "--secret", shared]):
                self.assertEqual(smoke.main(), 0)
        finally:
            patcher.stop()


if __name__ == "__main__":
    unittest.main()
