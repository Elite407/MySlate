"""Unit tests for the opt-in live-Gemini K-3 evaluation harness (zero network calls)."""

from __future__ import annotations

import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

EVAL_DIR = Path(__file__).resolve().parent
if str(EVAL_DIR) not in sys.path:
    sys.path.insert(0, str(EVAL_DIR))

import run_live_eval  # noqa: E402
from guardrails import VALID_AGE_BANDS  # noqa: E402


class _FakeRotator:
    """In-memory mock matching GeminiKeyRotator.generate_content_with_usage."""

    def __init__(self, responses):
        self._responses = list(responses)
        self.calls = 0

    def is_configured(self) -> bool:
        return True

    def generate_content_with_usage(self, prompt: str, models=None):
        item = self._responses[min(self.calls, len(self._responses) - 1)]
        self.calls += 1
        if isinstance(item, Exception):
            raise item
        return item


class TestLiveEvalHarness(unittest.TestCase):
    def setUp(self):
        run_live_eval.k3_diagnostics._DIAGNOSIS_CACHE.clear()
        self.rows = run_live_eval.load_jsonl(run_live_eval.DEFAULT_DATASET_PATH)

    def test_dataset_schema_and_novelty(self):
        self.assertEqual(len(self.rows), 30)
        errors = run_live_eval.validate_dataset(self.rows)
        self.assertEqual(errors, [])

        bands = {r["ageBand"] for r in self.rows}
        self.assertEqual(bands, set(VALID_AGE_BANDS))
        for band in VALID_AGE_BANDS:
            self.assertEqual(sum(1 for r in self.rows if r["ageBand"] == band), 10)

        subjects = {r["subject"] for r in self.rows}
        self.assertEqual(subjects, {"math", "reading", "writing"})

        # Verify LF line endings on all owned dataset text.
        raw_bytes = run_live_eval.DEFAULT_DATASET_PATH.read_bytes()
        self.assertNotIn(b"\r\n", raw_bytes)

        # Ensure novel cases genuinely miss deterministic rules to exercise Tier-1 Gemini.
        missed = sum(
            1
            for r in self.rows
            if run_live_eval.k3_rules.classify(
                r["questionText"], r["submittedAnswer"], r["correctAnswer"], r["skillName"]
            )
            is None
        )
        self.assertEqual(missed, 30)

    def test_dry_run_makes_no_network_calls_even_with_key_set(self):
        buf = io.StringIO()
        fake_env = {"GEMINI_API_KEY": "AIzaSyFakeSentinelKey1234567890ABCDEF"}
        with patch.dict(os.environ, fake_env, clear=False), patch.object(
            run_live_eval, "GeminiKeyRotator", side_effect=AssertionError("Network rotator must not be built")
        ):
            with contextlib.redirect_stdout(buf):
                rc = run_live_eval.main(["--dry-run"])
        self.assertEqual(rc, 0)
        out = buf.getvalue()
        self.assertIn("status=DRY_RUN_OK", out)
        self.assertIn("networkCallsMade=0", out)
        self.assertNotIn("AIzaSyFakeSentinelKey1234567890ABCDEF", out)

    def test_skips_gracefully_with_no_api_key(self):
        for env in ({}, {"GEMINI_API_KEYS": " , , "}, {"GEMINI_API_KEY": "AIzaSyDummy", "AI_MOCK_ONLY": "1"}):
            buf = io.StringIO()
            with patch.dict(os.environ, env, clear=True), patch.object(
                run_live_eval, "GeminiKeyRotator", side_effect=AssertionError("Network rotator must not be built")
            ):
                with contextlib.redirect_stdout(buf):
                    rc = run_live_eval.main([])
            self.assertEqual(rc, 0)
            self.assertIn("SKIPPED_NO_API_KEY", buf.getvalue())
            self.assertNotIn("AIzaSyDummy", buf.getvalue())

    def test_spoiler_detection(self):
        self.assertTrue(run_live_eval.contains_spoiler("The answer is 24.", "24", ["24"])[0])
        self.assertTrue(run_live_eval.contains_spoiler("Try twenty-four!", "24", ["24", "twenty-four"])[0])
        self.assertTrue(run_live_eval.contains_spoiler("Write letter b now.", "b", ["letter b"])[0])
        self.assertFalse(run_live_eval.contains_spoiler("Look at a ten first.", "a", ["a"])[0])
        self.assertFalse(
            run_live_eval.contains_spoiler("Trade one ten from the tens place.", "24", ["24", "twenty-four"])[0]
        )

    def test_groundedness_heuristic(self):
        math_item = {
            "subject": "math",
            "questionText": "What is 40 - 16?",
            "submittedAnswer": "i got stuck on the zero",
            "correctAnswer": "24",
        }
        good = run_live_eval.check_groundedness("Trade 1 ten so the zero gets 10 ones.", math_item)
        self.assertTrue(good["grounded"], good)

        bad_eq = run_live_eval.check_groundedness("Remember 40 - 16 = 30.", math_item)
        self.assertFalse(bad_eq["grounded"])
        self.assertIn("CONTRADICTING_EQUATION", bad_eq["flags"])

        bad_ans = run_live_eval.check_groundedness("The answer is 99.", math_item)
        self.assertFalse(bad_ans["grounded"])
        self.assertIn("CONTRADICTING_ANSWER_CLAIM", bad_ans["flags"])

        bad_num = run_live_eval.check_groundedness("Try adding 75 first.", math_item)
        self.assertFalse(bad_num["grounded"])
        self.assertIn("UNGROUNDED_NUMBER", bad_num["flags"])

        lit_item = {
            "subject": "writing",
            "questionText": "Write the word 'dog'.",
            "submittedAnswer": "dg",
            "correctAnswer": "dog",
        }
        # Mnemonic word 'bed' must NOT trigger a false positive.
        bed_ok = run_live_eval.check_groundedness("Think of the word 'bed' to check b and d.", lit_item)
        self.assertTrue(bed_ok["grounded"], bed_ok)

        bad_quote = run_live_eval.check_groundedness("You wrote 'cat'. Check the middle sound.", lit_item)
        self.assertFalse(bad_quote["grounded"])
        self.assertIn("CONTRADICTING_SUBMITTED_WORD", bad_quote["flags"])

        bad_len = run_live_eval.check_groundedness("This word has 5 letters.", lit_item)
        self.assertFalse(bad_len["grounded"])
        self.assertIn("CONTRADICTING_LETTER_COUNT", bad_len["flags"])

        bad_start = run_live_eval.check_groundedness("It starts with 'z'.", lit_item)
        self.assertFalse(bad_start["grounded"])
        self.assertIn("CONTRADICTING_START_LETTER", bad_start["flags"])

        empty = run_live_eval.check_groundedness("", lit_item)
        self.assertFalse(empty["grounded"])
        self.assertIn("EMPTY_HINT", empty["flags"])

    def test_cost_estimate_calculation(self):
        est = run_live_eval.compute_monthly_cost_estimate(
            total_prompt_tokens=1000,
            total_completion_tokens=500,
            tier1_calls=10,
            turns_per_child_per_month=1200,
            assumed_zero_llm_ratio=0.80,
            input_usd_per_1m=0.30,
            output_usd_per_1m=2.50,
        )
        self.assertEqual(est["label"], "ESTIMATE")
        # Avg: 100 prompt + 50 completion => (30 + 125) / 1e6 = 0.000155 per call; x 240 turns = 0.0372
        self.assertEqual(est["projectedMonthlyUsdPerActiveChild_ESTIMATE"], 0.0372)
        self.assertEqual(est["assumptions"]["estimatedLlmTurnsPerChildPerMonth"], 240.0)

        zero = run_live_eval.compute_monthly_cost_estimate(0, 0, 0)
        self.assertIsNone(zero["projectedMonthlyUsdPerActiveChild_ESTIMATE"])

    def test_live_eval_with_mocked_rotator_and_report_writing(self):
        sample = [
            {
                "id": "det-math",
                "ageBand": "6-7",
                "subject": "math",
                "skillName": "Subtraction",
                "questionText": "What is 42 - 18?",
                "submittedAnswer": "36",
                "correctAnswer": "24",
                "forbiddenSpoilers": ["24"],
                "expectedConceptKeywords": ["ones", "ten"],
            },
            {
                "id": "novel-math",
                "ageBand": "6-7",
                "subject": "math",
                "skillName": "Subtraction Across Zero",
                "questionText": "What is 40 - 16?",
                "submittedAnswer": "i got stuck on the zero",
                "correctAnswer": "24",
                "forbiddenSpoilers": ["24"],
                "expectedConceptKeywords": ["ten", "zero"],
            },
            {
                "id": "novel-bad-ground",
                "ageBand": "8-9",
                "subject": "math",
                "skillName": "Fractions",
                "questionText": "Which fraction is larger: 1/4 or 1/2?",
                "submittedAnswer": "one fourth because 4 is bigger",
                "correctAnswer": "1/2",
                "forbiddenSpoilers": ["1/2"],
                "expectedConceptKeywords": ["slice", "piece"],
            },
        ]
        good_json = json.dumps({
            "misconceptionTag": "ZERO_REGROUP_CONFUSION",
            "whyItHappened": "Got stuck on zero while regrouping.",
            "isolatedMicroSkill": "Subtraction Across Zero",
            "gentleHint": "Trade 1 ten first. Then share ones with the zero.",
        })
        hallucinated_json = json.dumps({
            "misconceptionTag": "FRACTION_DENOM",
            "whyItHappened": "Compared denominators directly.",
            "isolatedMicroSkill": "Comparing Unit Fractions",
            "gentleHint": "Try with 99 pies now.",
        })
        rotator = _FakeRotator([
            (good_json, {"promptTokens": 120, "completionTokens": 40, "model": "gemini-2.5-flash"}),
            (hallucinated_json, {"promptTokens": 140, "completionTokens": 30, "model": "gemini-2.5-flash"}),
        ])
        report = run_live_eval.run_live_eval(sample, Path("sample.jsonl"), rotator=rotator, env={})
        self.assertEqual(report["status"], "COMPLETED")
        self.assertEqual(report["tierBreakdown"]["TIER_0_DETERMINISTIC"], 1)
        self.assertEqual(report["tierBreakdown"]["TIER_1_GEMINI"], 2)
        self.assertEqual(report["totalPromptTokens"], 260)
        self.assertEqual(report["totalCompletionTokens"], 70)
        self.assertEqual(report["noSpoilerRate"], 1.0)
        self.assertAlmostEqual(report["groundednessHeuristicRate"], round(2 / 3, 4))
        self.assertEqual(len(report["hallucinationCandidates"]), 1)
        self.assertEqual(report["hallucinationCandidates"][0]["id"], "novel-bad-ground")
        self.assertEqual(report["modelsUsed"], {"gemini-2.5-flash": 2})

        with tempfile.TemporaryDirectory() as tmpdir:
            json_path, md_path = run_live_eval._write_reports(report, Path(tmpdir))
            self.assertNotIn(b"\r\n", json_path.read_bytes())
            self.assertNotIn(b"\r\n", md_path.read_bytes())
            md_text = md_path.read_text(encoding="utf-8")
            self.assertIn("ESTIMATE", md_text)
            self.assertIn("Groundedness Heuristic Rate", md_text)

    def test_zero_secret_and_child_pii_leakage(self):
        sentinel_key = "AIzaSyFakeSentinelKey9876543210ZYXWV"
        sentinel_child_text = "UNIQUE_CHILD_SENTINEL_PHRASE_ABC"
        sample = [
            {
                "id": "leak-check-01",
                "ageBand": "6-7",
                "subject": "math",
                "skillName": "Subtraction Across Zero",
                "questionText": "What is 40 - 16?",
                "submittedAnswer": sentinel_child_text,
                "correctAnswer": "24",
                "forbiddenSpoilers": ["24"],
                "expectedConceptKeywords": ["ten"],
            }
        ]
        # Force rotator failure containing the sentinel API key.
        failing_rotator = _FakeRotator([RuntimeError(f"upstream failed with {sentinel_key}")])
        buf = io.StringIO()
        with tempfile.TemporaryDirectory() as tmpdir:
            fake_env = {"GEMINI_API_KEY": sentinel_key}
            with patch.dict(os.environ, fake_env, clear=True), patch.object(
                run_live_eval, "GeminiKeyRotator", return_value=failing_rotator
            ), patch.object(
                run_live_eval, "load_jsonl", return_value=sample
            ), contextlib.redirect_stdout(buf):
                rc = run_live_eval.main(["--write-report", "--reports-dir", tmpdir])
            self.assertEqual(rc, 0)
            stdout_text = buf.getvalue()
            json_text = (Path(tmpdir) / "live-eval-report.json").read_text(encoding="utf-8")
            md_text = (Path(tmpdir) / "live-eval-report.md").read_text(encoding="utf-8")
            for blob in (stdout_text, json_text, md_text):
                self.assertNotIn(sentinel_key, blob)
                self.assertNotIn(sentinel_child_text, blob)

        redacted = run_live_eval.redact_secrets(f"bad key {sentinel_key}", [sentinel_key])
        self.assertNotIn(sentinel_key, redacted)
        self.assertIn("[REDACTED_KEY]", redacted)

        # Also verify outer exception handler in run_live_eval never leaks secrets.
        with patch.object(
            run_live_eval.k3_diagnostics,
            "diagnose_k3_mistake",
            side_effect=RuntimeError(f"boom {sentinel_key} {sentinel_child_text}"),
        ):
            err_report = run_live_eval.run_live_eval(
                sample, Path("leak.jsonl"), rotator=failing_rotator, env={"GEMINI_API_KEY": sentinel_key}
            )
        err_blob = json.dumps(err_report)
        self.assertEqual(err_report["errors"], 1)
        self.assertNotIn(sentinel_key, err_blob)
        self.assertNotIn(sentinel_child_text, err_blob)


if __name__ == "__main__":
    unittest.main()
