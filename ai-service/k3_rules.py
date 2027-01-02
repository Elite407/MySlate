"""
K-3 misconception classifier on the shared, versioned rule table (Phase 3.5 Step 4).

The rule table (tags, confidences, micro-skills, parent reasons, child hints, lexicon) is JSON shared
with the Java backend: canonical copy in backend/src/main/resources/k3/, mirrored at ai-service/k3/,
with a checksum test on each side. The bug *simulators* stay in code here and in
K3MisconceptionClassifier.java; eval/datasets/k3-classifier-fixtures.jsonl is read by both suites so the
two implementations cannot drift apart again.

Arithmetic is diagnosed by simulating the column algorithm with each candidate bug injected and comparing
the child's digits with each buggy result, so 3-digit and across-zero borrowing generalise. When more than
one bug explains the answer the result is AMBIGUOUS_REGROUPING with a disambiguating probe question.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
from typing import Any, Dict, List, Optional, Tuple

RULES_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "k3", "k3-misconception-rules.v1.json")

with open(RULES_FILE, "rb") as _fh:
    _RAW = _fh.read()
RULES: Dict[str, Any] = json.loads(_RAW.decode("utf-8"))
RULES_SHA256 = hashlib.sha256(_RAW).hexdigest()
RULES_VERSION = RULES["version"]
# A mistake Gemini names must be one of ours, or "the same mistake again" could never be recognised.
# Left out: the two that are not a mistake's name, "ask a follow-up question" and "practise more".
NOVEL_TAG = "NOVEL_CONCEPT_GAP"
MODEL_TAGS = sorted(set(RULES["rules"]) - {"AMBIGUOUS_REGROUPING", RULES["fallbackTag"]}) + [NOVEL_TAG]

_LEXICON = frozenset(RULES["lexicon"])
_DIGRAPHS = tuple(RULES["consonantDigraphs"])
_VOWEL_TEAMS = tuple(RULES["vowelTeams"])
_MULTI_GRAPHEMES = tuple(sorted(_DIGRAPHS + _VOWEL_TEAMS, key=len, reverse=True))
_VOWELS = set("aeiou")

_EXPR_RE = re.compile(r"(\d+)\s*([+\-xX*×÷/])\s*(\d+)")
_INT_RE = re.compile(r"\d+")
_PLACEHOLDER_RE = re.compile(r"\{(\w+)\}")

SFL = "SUBTRACTION_SMALLER_FROM_LARGER"
FORGOT_BORROW = "SUBTRACTION_FORGOT_BORROW"
BORROW_ZERO = "SUBTRACTION_BORROW_ACROSS_ZERO"
CARRY_DROPPED = "ADDITION_FORGOT_CARRY"
CARRY_CONCAT = "ADDITION_CARRY_CONCATENATED"
AMBIGUOUS = "AMBIGUOUS_REGROUPING"

_OP_WORDS = {"+": "addition", "-": "subtraction", "x": "multiplication", "/": "division"}


# ---- templates ---------------------------------------------------------------------------------

def fill(template: str, params: Dict[str, Any]) -> str:
    """Replace {name} placeholders; unknown names become empty. Identical to the Java implementation."""
    return _PLACEHOLDER_RE.sub(lambda m: str(params.get(m.group(1), "")), template or "")


def _result(rule_id: str, params: Dict[str, Any], skill_name: str, tag_suffix: str = "",
            probe: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    rule = RULES["rules"][rule_id]
    out = {
        "status": "DIAGNOSED",
        "ruleId": rule_id,
        "misconceptionTag": rule_id + (("_" + tag_suffix.upper()) if tag_suffix else ""),
        "confidence": rule["confidence"],
        "isolatedMicroSkill": skill_name or fill(rule["microSkill"], params),
        "whyItHappened": fill(rule["parentReason"], params),
        "gentleHint": fill(rule["childHint"], params),
    }
    if probe:
        out["probe"] = probe
    return out


def _correct() -> Dict[str, Any]:
    return {"status": "CORRECT", "ruleId": None, "misconceptionTag": None, "confidence": 1.0}


# ---- arithmetic: parsing -----------------------------------------------------------------------

def _normalize_op(op: str) -> str:
    return {"X": "x", "*": "x", "×": "x", "÷": "/"}.get(op, op)


def parse_expression(question_text: str) -> Optional[Tuple[int, str, int]]:
    """
    The expression the question asks about. Prefers the one followed by '=' or '?', otherwise the last one,
    so "Unit 2 - 1: What is 5 + 3?" parses 5 + 3, not 2 - 1.
    """
    text = question_text or ""
    matches = list(_EXPR_RE.finditer(text))
    if not matches:
        return None
    chosen = None
    for m in matches:
        if re.match(r"\s*[=?]", text[m.end():]):
            chosen = m
            break
    m = chosen or matches[-1]
    return int(m.group(1)), _normalize_op(m.group(2)), int(m.group(3))


def _apply(a: int, op: str, b: int) -> Optional[int]:
    if op == "+":
        return a + b
    if op == "-":
        return a - b
    if op == "x":
        return a * b
    if op == "/" and b != 0 and a % b == 0:
        return a // b
    return None


def parse_word_problem(question_text: str) -> Optional[Tuple[int, str, int]]:
    text = (question_text or "").lower()
    nums = [int(n) for n in _INT_RE.findall(text)]
    if len(nums) < 2:
        return None
    cues = RULES["wordProblemCues"]
    if re.search(r"\bhow many more\b|\bdifference\b", text):
        chosen = ["-"]  # comparison: "more" here does not mean joining
    else:
        hits = {op: any(re.search(r"\b" + re.escape(c) + r"\b", text) for c in cues[key])
                for op, key in (("+", "add"), ("-", "subtract"), ("x", "multiply"), ("/", "divide"))}
        chosen = [op for op, hit in hits.items() if hit]
    if len(chosen) != 1:
        return None  # no cue, or contradictory cues: leave it to Tier 1
    a, b = nums[0], nums[1]
    op = chosen[0]
    if op in ("-", "/") and b > a:
        a, b = b, a
    return a, op, b


# ---- arithmetic: column simulators -------------------------------------------------------------

def _digits(n: int, width: int) -> List[int]:
    return [(n // 10 ** i) % 10 for i in range(width)]  # ones first


def _from_digits(ds: List[int]) -> int:
    return sum(d * 10 ** i for i, d in enumerate(ds))


def simulate_subtraction(a: int, b: int, bug: Optional[str]) -> Optional[int]:
    """Standard borrowing algorithm, optionally with one bug injected. None if a < b."""
    if a < b or a < 0 or b < 0:
        return None
    width = len(str(a))
    top, bottom, out = _digits(a, width), _digits(b, width), []
    for i in range(width):
        if bug == SFL:
            out.append(abs(top[i] - bottom[i]))
            continue
        if top[i] < bottom[i]:
            if bug == FORGOT_BORROW:
                top[i] += 10  # trades a ten in, never takes it from the next column
            else:
                j = i + 1
                while j < width and top[j] == 0:
                    j += 1
                if j == width:
                    return None
                top[j] -= 1
                for k in range(j - 1, i, -1):
                    top[k] = 10 if bug == BORROW_ZERO else 9  # a zero that lent should keep 9
                top[i] += 10
        out.append(top[i] - bottom[i])
    return _from_digits(out)


def simulate_addition(a: int, b: int, bug: Optional[str]) -> int:
    width = max(len(str(a)), len(str(b)))
    x, y = _digits(a, width), _digits(b, width)
    if bug == CARRY_CONCAT:
        return int("".join(str(x[i] + y[i]) for i in reversed(range(width))))
    total, carry = 0, 0
    for i in range(width):
        s = x[i] + y[i] + carry
        total += (s % 10) * 10 ** i
        carry = 0 if bug == CARRY_DROPPED else s // 10
    return total + carry * 10 ** width


_SUB_BUGS = (SFL, FORGOT_BORROW, BORROW_ZERO)
_ADD_BUGS = (CARRY_DROPPED, CARRY_CONCAT)


def _bug_outputs(a: int, op: str, b: int) -> Dict[str, int]:
    """Bug -> its answer, keeping only bugs that change the answer on this item."""
    correct = _apply(a, op, b)
    outs: Dict[str, int] = {}
    if op == "-":
        for bug in _SUB_BUGS:
            r = simulate_subtraction(a, b, bug)
            if r is not None and r != correct:
                outs[bug] = r
    elif op == "+":
        for bug in _ADD_BUGS:
            r = simulate_addition(a, b, bug)
            if r != correct:
                outs[bug] = r
    return outs


def disambiguating_probe(a: int, op: str, b: int, bugs: List[str]) -> Optional[Dict[str, Any]]:
    """
    A nearby item on which every candidate bug, and the correct method, give different answers.
    For 42 - 17 (smaller-from-larger and forgot-borrow both give 35) this is 43 - 17: 34 vs 36.
    """
    width = len(str(a))
    for delta in (1, -1, 2, -2, 3, -3, 4, -4, 6, -6, 7, -7, 8, -8, 9, -9):
        for left, right in ((a + delta, b), (a, b + delta)):
            if left <= 0 or right <= 0 or len(str(left)) != width or left <= right:
                continue
            correct = _apply(left, op, right)
            outs = _bug_outputs(left, op, right)
            if not all(bug in outs for bug in bugs):
                continue
            answers = [outs[bug] for bug in bugs]
            if len(set(answers)) == len(answers) and correct not in answers:
                sign = "-" if op == "-" else "+"
                return {
                    "questionText": f"What is {left} {sign} {right}?",
                    "correctAnswer": str(correct),
                    "candidates": {bug: str(outs[bug]) for bug in bugs},
                }
    return None


def _arith_params(a: int, op: str, b: int, submitted: int, correct: int, skill: str) -> Dict[str, Any]:
    return {
        "left": a, "right": b, "op": "x" if op == "x" else op, "submitted": submitted, "correct": correct,
        "onesL": a % 10, "onesR": b % 10, "skill": skill or "this skill",
    }


def classify_arithmetic(question_text: str, submitted_answer: str, correct_answer: str,
                        skill_name: str = "") -> Optional[Dict[str, Any]]:
    sub_m = _INT_RE.search(str(submitted_answer or ""))
    if sub_m is None:
        return None
    corr_text = (correct_answer or "").strip()
    if corr_text and not re.fullmatch(r"\s*\d+\s*", corr_text):
        return None  # the key is a word: this is not an arithmetic item
    sub = int(sub_m.group(0))

    expr = parse_expression(question_text)
    word_problem = expr is None
    if word_problem:
        expr = parse_word_problem(question_text)
    if expr is None:
        return None
    a, op, b = expr
    correct = int(corr_text) if corr_text else _apply(a, op, b)
    if correct is None:
        return None
    if sub == correct:
        return _correct()
    params = _arith_params(a, op, b, sub, correct, skill_name)

    if word_problem:
        for other in ("+", "-", "x", "/"):
            if other != op and _apply(a, other, b) == sub:
                params.update(usedOp=_OP_WORDS[other], neededOp=_OP_WORDS[op])
                return _result("WORD_PROBLEM_WRONG_OPERATION", params, skill_name)

    if op in ("+", "-"):
        matches = [bug for bug, out in _bug_outputs(a, op, b).items() if out == sub]
        if len(matches) == 1:
            return _result(matches[0], params, skill_name)
        if len(matches) > 1:
            probe = disambiguating_probe(a, op, b, matches)
            if probe is not None:
                # Each candidate carries what to tell the parent and child once the probe resolves it.
                probe["candidates"] = {
                    bug: {
                        "answer": answer,
                        "confidence": RULES["rules"][bug]["confidence"],
                        "parentReason": fill(RULES["rules"][bug]["parentReason"], params),
                        "childHint": fill(RULES["rules"][bug]["childHint"], params),
                    }
                    for bug, answer in probe["candidates"].items()
                }
            return _result(AMBIGUOUS, params, skill_name, probe=probe)
        if (op == "-" and sub == a + b) or (op == "+" and sub == abs(a - b)):
            return _result("OPERATION_CONFUSION", params, skill_name)
    elif op == "x":
        if sub == a + b:
            return _result("MULTIPLICATION_ADDED_INSTEAD", params, skill_name)
        if sub in (a * (b - 1), a * (b + 1), (a - 1) * b, (a + 1) * b):
            return _result("MULTIPLICATION_SKIP_COUNT_SLIP", params, skill_name)
    elif op == "/":
        if sub == a * b:
            return _result("DIVISION_MULTIPLIED_INSTEAD", params, skill_name)
        if abs(sub - correct) == 1:
            return _result("DIVISION_GROUP_COUNT_SLIP", params, skill_name)

    if correct >= 10 and sub >= 10 and str(sub) == str(correct)[::-1]:
        return _result("PLACE_VALUE_DIGIT_SWAP", params, skill_name)
    if correct != 0 and sub != 0 and (sub == correct * 10 or correct == sub * 10):
        return _result("PLACE_VALUE_SHIFT", params, skill_name)
    limit = RULES["countingOnMax"]
    if abs(sub - correct) == 1 and correct <= limit and max(a, b) <= limit:
        return _result("COUNTING_OFF_BY_ONE", params, skill_name)
    return _result("ARITHMETIC_COMPUTATION_SLIP", params, skill_name)


# ---- literacy ----------------------------------------------------------------------------------

def clean_word(text: Optional[str]) -> str:
    return re.sub(r"[^a-z]", "", (text or "").strip().lower())


def graphemes(word: str) -> List[str]:
    """Greedy left-to-right split into digraphs, vowel teams and single letters: school -> s, ch, oo, l."""
    out, i = [], 0
    while i < len(word):
        for g in _MULTI_GRAPHEMES:
            if word.startswith(g, i):
                out.append(g)
                i += len(g)
                break
        else:
            out.append(word[i])
            i += 1
    return out


def _phonetic_alternate(grapheme: str, written: str, word: str) -> bool:
    for alt in RULES["phoneticAlternates"]:
        if alt["grapheme"] == grapheme and alt["written"] == written and re.search(alt["contextPattern"], word):
            return True
    return False


def classify_literacy(question_text: str, submitted_answer: str, correct_answer: str,
                      skill_name: str = "") -> Optional[Dict[str, Any]]:
    sub, corr = clean_word(submitted_answer), clean_word(correct_answer)
    if not sub or len(corr) < 2:
        return None
    if len((correct_answer or "").split()) > 2:
        return None  # sentence answers: single-word phonics does not apply
    if sub == corr:
        return _correct()
    params = {"submitted": sub, "correct": corr, "skill": skill_name or "this skill"}

    if len(sub) == len(corr):
        diffs = [(s, c) for s, c in zip(sub, corr) if s != c]
        for pair, rule in (({"b", "d"}, "LETTER_REVERSAL_BD"), ({"p", "q"}, "LETTER_REVERSAL_PQ")):
            if diffs and all({s, c} == pair for s, c in diffs):
                # bog -> dog: both are real words, so it may be a different word rather than a reversal
                return _result("REAL_WORD_SUBSTITUTION" if sub in _LEXICON else rule, params, skill_name)

    if corr.endswith("e") and len(corr) >= 4 and sub == corr[:-1]:
        return _result("SILENT_E_OMISSION", params, skill_name)

    g_sub, g_corr = graphemes(sub), graphemes(corr)
    if len(g_sub) == len(g_corr):
        diffs = [(s, c) for s, c in zip(g_sub, g_corr) if s != c]
        if len(diffs) == 1:
            written, grapheme = diffs[0]
            params.update(written=written, grapheme=grapheme)
            if _phonetic_alternate(grapheme, written, corr):
                return _result("PHONETIC_SPELLING", params, skill_name)
            if grapheme in _DIGRAPHS:
                return _result("DIGRAPH_CONFUSION", params, skill_name, tag_suffix=grapheme)
            if grapheme in _VOWEL_TEAMS:
                return _result("VOWEL_TEAM_CONFUSION", params, skill_name, tag_suffix=grapheme)
            if grapheme in _VOWELS and written in _VOWELS and len(corr) <= 5:
                return _result("SHORT_VOWEL_SWAP", params, skill_name)

    if len(sub) == len(corr) and sorted(sub) == sorted(corr):
        return _result("LETTER_ORDER_TRANSPOSITION", params, skill_name)
    return None


def classify(question_text: str, submitted_answer: str, correct_answer: str,
             skill_name: str = "") -> Optional[Dict[str, Any]]:
    """Deterministic classification, or None when no rule applies (the caller may then try Tier 1)."""
    result = classify_arithmetic(question_text, submitted_answer, correct_answer, skill_name)
    if result is None:
        result = classify_literacy(question_text, submitted_answer, correct_answer, skill_name)
    return result


def fallback(submitted_answer: str, skill_name: str = "") -> Dict[str, Any]:
    params = {"submitted": submitted_answer, "skill": skill_name or "this skill"}
    return _result(RULES["fallbackTag"], params, skill_name)
