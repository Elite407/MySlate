"""A fast start (the Gemini SDK loads later) and honest handling of Gemini failures."""

import os
import subprocess
import sys
import threading
import unittest
from unittest.mock import patch

import gemini_rotator
import k3_diagnostics
from gemini_rotator import GeminiKeyRotator
from k3_diagnostics import RoutingTelemetry, diagnose_k3_mistake

# No rule explains this answer, so it needs Gemini.
NOVEL = ("Which word means happy?", "table", "glad", "Vocabulary", "6-7")
GOOD = '{"misconceptionTag":"MEANING","whyItHappened":"w","isolatedMicroSkill":"words","gentleHint":"Look at the word."}'


class _Gemini:
    def __init__(self, reply):
        self.reply = reply
        self.calls = 0

    def is_configured(self):
        return True

    def generate_content_with_usage(self, prompt):
        self.calls += 1
        if isinstance(self.reply, Exception):
            raise self.reply
        return self.reply, {}


class StartupTests(unittest.TestCase):
    def test_importing_the_app_does_not_load_the_gemini_sdk(self):
        code = "import sys, app; sys.exit(1 if 'google.genai' in sys.modules else 0)"
        done = subprocess.run([sys.executable, "-c", code], cwd=os.path.dirname(os.path.abspath(__file__)))
        self.assertEqual(done.returncode, 0)

    def test_a_call_gives_up_in_time_while_the_sdk_is_still_loading(self):
        release = threading.Event()
        loading = threading.Thread(target=release.wait, daemon=True)
        loading.start()
        try:
            with patch.object(gemini_rotator, "_sdk_loading", loading):
                with self.assertRaises(TimeoutError):
                    GeminiKeyRotator(api_keys=["k"], timeout_ms=500).generate_content("hi")
        finally:
            release.set()


class LlmFailureTests(unittest.TestCase):
    def setUp(self):
        k3_diagnostics._DIAGNOSIS_CACHE.clear()
        self.telemetry = RoutingTelemetry(redis_url="")
        patcher = patch.object(k3_diagnostics, "ROUTING_TELEMETRY", self.telemetry)
        patcher.start()
        self.addCleanup(patcher.stop)

    def test_a_failure_is_not_remembered(self):
        for failure in (TimeoutError("slow"), "not json"):
            broken, working = _Gemini(failure), _Gemini(GOOD)
            k3_diagnostics._DIAGNOSIS_CACHE.clear()
            self.assertEqual(diagnose_k3_mistake(*NOVEL, rotator=broken)["misconceptionTag"], "CONCEPT_PRACTICE_NEEDED")
            self.assertEqual(diagnose_k3_mistake(*NOVEL, rotator=working)["misconceptionTag"], "MEANING")
            self.assertEqual(working.calls, 1)

    def test_a_failure_is_not_counted_as_solved_by_rules(self):
        diagnose_k3_mistake(*NOVEL, rotator=_Gemini(TimeoutError("slow")))
        seen = self.telemetry.snapshot()
        self.assertEqual((seen["llmFailed"], seen["tier0Deterministic"], seen["localZeroLlmRatio"]), (1, 0, 0.0))

    def test_the_log_never_repeats_the_childs_words(self):
        with self.assertLogs("k3_diagnostics", "WARNING") as logs:
            diagnose_k3_mistake(*NOVEL, rotator=_Gemini(ValueError("prompt was: table")))
        self.assertNotIn("table", " ".join(logs.output))

    def test_keys_take_turns_across_requests(self):
        with patch.dict(os.environ, {"GEMINI_API_KEYS": "k1,k2"}):
            first, second = k3_diagnostics._default_rotator(), k3_diagnostics._default_rotator()
            self.assertIs(first, second)
            self.assertEqual([next(first.key_cycle), next(second.key_cycle)], ["k1", "k2"])


if __name__ == "__main__":
    unittest.main()
