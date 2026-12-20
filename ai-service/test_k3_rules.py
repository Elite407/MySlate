"""Phase 3.5 Step 4: shared rule table, correctness guard, place-value traces and the disambiguating probe."""

import hashlib
import json
import os
import unittest
from unittest.mock import patch

import k3_rules
from k3_diagnostics import RULES_VERSION, diagnose_k3_mistake

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
CANONICAL_RULES = os.path.join(REPO, "backend", "src", "main", "resources", "k3", "k3-misconception-rules.v1.json")
FIXTURES = os.path.join(REPO, "eval", "datasets", "k3-classifier-fixtures.jsonl")


def _sha(path):
    with open(path, "rb") as fh:
        return hashlib.sha256(fh.read()).hexdigest()


def _fixtures():
    with open(FIXTURES, encoding="utf-8") as fh:
        return [json.loads(line) for line in fh if line.strip()]


class TestSharedRuleTable(unittest.TestCase):

    def test_mirror_is_byte_identical_to_the_backend_copy(self):
        self.assertEqual(_sha(CANONICAL_RULES), _sha(k3_rules.RULES_FILE),
                         "ai-service/k3 has drifted from backend/src/main/resources/k3: copy the canonical file")
        self.assertEqual(k3_rules.RULES_SHA256, _sha(CANONICAL_RULES))

    def test_every_rule_has_the_fields_both_runtimes_need(self):
        for tag, rule in k3_rules.RULES["rules"].items():
            for field in ("domain", "confidence", "microSkill", "parentReason", "childHint"):
                self.assertIn(field, rule, f"{tag} is missing {field}")
            self.assertTrue(0.0 < rule["confidence"] <= 1.0)
            self.assertNotIn("{correct}", rule["childHint"], f"{tag}: the child hint may not name the answer")

    def test_cache_key_carries_the_rule_version_and_checksum(self):
        self.assertIn(k3_rules.RULES_VERSION, RULES_VERSION)
        self.assertIn(k3_rules.RULES_SHA256[:12], RULES_VERSION)

    def test_template_fill_matches_the_java_contract(self):
        self.assertEqual(k3_rules.fill("In {left} - {right}: {missing}!", {"left": 42, "right": 17}), "In 42 - 17: !")


class TestClassifierFixtures(unittest.TestCase):
    """The same JSONL is read by K3MisconceptionClassifierTest on the Java side."""

    def test_every_shared_fixture(self):
        fixtures = _fixtures()
        self.assertGreaterEqual(len(fixtures), 40)
        for f in fixtures:
            with self.subTest(f["id"]):
                res = k3_rules.classify(f["question"], f["submitted"], f["correct"])
                status = "NONE" if res is None else res["status"]
                self.assertEqual(status, f["status"])
                self.assertEqual(None if res is None else res["misconceptionTag"], f["tag"])
                if f.get("probeQuestion"):
                    self.assertEqual(res["probe"]["questionText"], f["probeQuestion"])
                    self.assertEqual({t: c["answer"] for t, c in res["probe"]["candidates"].items()},
                                     f["probeCandidates"])


class TestPlaceValueTraces(unittest.TestCase):

    def test_simulators(self):
        self.assertEqual(k3_rules.simulate_subtraction(42, 17, None), 25)
        self.assertEqual(k3_rules.simulate_subtraction(42, 17, k3_rules.SFL), 35)
        self.assertEqual(k3_rules.simulate_subtraction(42, 17, k3_rules.FORGOT_BORROW), 35)
        self.assertEqual(k3_rules.simulate_subtraction(102, 17, None), 85)
        self.assertEqual(k3_rules.simulate_subtraction(102, 17, k3_rules.BORROW_ZERO), 95)
        self.assertEqual(k3_rules.simulate_subtraction(1003, 8, None), 995)
        self.assertEqual(k3_rules.simulate_subtraction(1003, 8, k3_rules.BORROW_ZERO), 1105)
        self.assertIsNone(k3_rules.simulate_subtraction(17, 42, None))
        self.assertEqual(k3_rules.simulate_addition(28, 15, None), 43)
        self.assertEqual(k3_rules.simulate_addition(99, 1, None), 100)
        self.assertEqual(k3_rules.simulate_addition(28, 15, k3_rules.CARRY_DROPPED), 33)
        self.assertEqual(k3_rules.simulate_addition(28, 15, k3_rules.CARRY_CONCAT), 313)

    def test_collision_happens_exactly_when_the_ones_digits_differ_by_five(self):
        for a in range(20, 100):
            for b in range(10, a):
                if a % 10 >= b % 10:
                    continue
                collide = (k3_rules.simulate_subtraction(a, b, k3_rules.SFL)
                           == k3_rules.simulate_subtraction(a, b, k3_rules.FORGOT_BORROW))
                self.assertEqual(collide, (b % 10) - (a % 10) == 5, f"{a} - {b}")

    def test_every_ambiguous_two_digit_item_gets_a_separating_probe(self):
        for a in range(20, 100):
            for b in range(10, a):
                if (b % 10) - (a % 10) != 5:
                    continue
                probe = k3_rules.disambiguating_probe(a, "-", b, [k3_rules.SFL, k3_rules.FORGOT_BORROW])
                self.assertIsNotNone(probe, f"{a} - {b}")
                answers = [c for c in probe["candidates"].values()]
                self.assertEqual(len(set(answers)), 2)
                self.assertNotIn(probe["correctAnswer"], answers)

    def test_expression_is_anchored_to_the_question(self):
        self.assertEqual(k3_rules.parse_expression("Unit 2 - 1: What is 5 + 3?"), (5, "+", 3))
        self.assertEqual(k3_rules.parse_expression("Page 4: 12 x 3 = ?"), (12, "x", 3))
        self.assertEqual(k3_rules.parse_expression("Lesson 1 - 2 practice. Solve 9 - 4"), (9, "-", 4))


class TestDiagnosisEndToEnd(unittest.TestCase):

    def test_correct_answer_returns_correct_not_a_slip(self):
        with patch.dict(os.environ, {"AI_MOCK_ONLY": "1"}):
            res = diagnose_k3_mistake("What is 42 - 17?", "25", "25", skill_name="Subtraction")
        self.assertEqual(res["status"], "CORRECT")
        self.assertIsNone(res["misconceptionTag"])
        self.assertFalse(res["llmCalled"])

    def test_ambiguous_answer_carries_a_child_safe_probe(self):
        with patch.dict(os.environ, {"AI_MOCK_ONLY": "1"}):
            res = diagnose_k3_mistake("What is 42 - 17?", "35", "25", skill_name="Subtraction", age_band="6-7")
        self.assertEqual(res["misconceptionTag"], "AMBIGUOUS_REGROUPING")
        self.assertAlmostEqual(res["confidence"], 0.55)
        probe = res["probe"]
        self.assertEqual(probe["questionText"], "What is 43 - 17?")
        self.assertEqual(probe["correctAnswer"], "26")
        for cand in probe["candidates"].values():
            self.assertNotIn("26", cand["childHint"])
        self.assertNotIn("25", res["gentleHint"])

    def test_school_no_longer_gets_a_ch_team_hint(self):
        with patch.dict(os.environ, {"AI_MOCK_ONLY": "1"}):
            res = diagnose_k3_mistake("Spell school", "skool", "school")
        self.assertEqual(res["misconceptionTag"], "PHONETIC_SPELLING")
        self.assertNotIn("team", res["gentleHint"].lower())


if __name__ == "__main__":
    unittest.main()
