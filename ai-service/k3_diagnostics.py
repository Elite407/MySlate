"""
K-3 Deterministic-First Misconception Diagnosis & Tiered Routing Engine (Option B Phase 3).

Targets ~80% zero-LLM local resolution across elementary arithmetic and early reading/writing
atomic skills, reserving Gemini calls only for novel/unclassified attempts.
"""

from collections import OrderedDict
import json
import re
from threading import Lock
from typing import Any, Dict, List, Optional, Tuple

from gemini_rotator import GeminiKeyRotator
from guardrails import (
    DEFAULT_AGE_BAND,
    answer_leaks,
    normalize_age_band,
    prompt_safe,
    sanitize_and_guard_input,
    validate_child_output,
)


_BINARY_ARITH_RE = re.compile(r"(-?\d+)\s*([+\-xX*÷/])\s*(-?\d+)")
_INT_RE = re.compile(r"-?\d+")


class RoutingTelemetry:
    """Thread-safe in-memory counter for tiered inference economics."""

    def __init__(self) -> None:
        self._lock = Lock()
        self.total_requests = 0
        self.tier0_deterministic = 0
        self.tier0_cache = 0
        self.tier1_gemini = 0
        self.guardrail_blocked = 0

    def record(self, tier: str) -> None:
        with self._lock:
            self.total_requests += 1
            if tier == "TIER_0_DETERMINISTIC":
                self.tier0_deterministic += 1
            elif tier == "TIER_0_CACHE":
                self.tier0_cache += 1
            elif tier == "TIER_1_GEMINI":
                self.tier1_gemini += 1
            elif tier == "GUARDRAIL_BLOCKED":
                self.guardrail_blocked += 1

    def snapshot(self) -> Dict[str, Any]:
        with self._lock:
            local_hits = self.tier0_deterministic + self.tier0_cache
            denom = max(1, self.total_requests - self.guardrail_blocked)
            return {
                "totalRequests": self.total_requests,
                "tier0Deterministic": self.tier0_deterministic,
                "tier0Cache": self.tier0_cache,
                "tier1Gemini": self.tier1_gemini,
                "guardrailBlocked": self.guardrail_blocked,
                "localZeroLlmRatio": round(local_hits / denom, 4) if self.total_requests else 1.0,
            }


# Bump whenever classifier rules, hint copy or output guardrails change, so cached results
# produced under older rules are never served again.
RULES_VERSION = "k3-diag-2026.12-v2"

_CACHE_LOCK = Lock()
_DIAGNOSIS_CACHE: "OrderedDict[Tuple[str, ...], Dict[str, Any]]" = OrderedDict()
_MAX_CACHE_SIZE = 512
ROUTING_TELEMETRY = RoutingTelemetry()


def _cache_get(key: Tuple[str, ...]) -> Optional[Dict[str, Any]]:
    with _CACHE_LOCK:
        val = _DIAGNOSIS_CACHE.get(key)
        if val is not None:
            _DIAGNOSIS_CACHE.move_to_end(key)
            return dict(val)
        return None


def _cache_put(key: Tuple[str, ...], value: Dict[str, Any]) -> None:
    with _CACHE_LOCK:
        _DIAGNOSIS_CACHE[key] = dict(value)
        _DIAGNOSIS_CACHE.move_to_end(key)
        while len(_DIAGNOSIS_CACHE) > _MAX_CACHE_SIZE:
            _DIAGNOSIS_CACHE.popitem(last=False)


def _extract_first_int(text: Optional[str]) -> Optional[int]:
    if text is None:
        return None
    m = _INT_RE.search(str(text).strip())
    if not m:
        return None
    try:
        return int(m.group(0))
    except ValueError:
        return None


def _diagnose_arithmetic(
    question_text: str,
    submitted_answer: str,
    correct_answer: str,
    skill_name: str,
) -> Optional[Dict[str, Any]]:
    match = _BINARY_ARITH_RE.search(question_text or "")
    sub_num = _extract_first_int(submitted_answer)
    if not match or sub_num is None:
        return None

    left = int(match.group(1))
    op = match.group(2)
    right = int(match.group(3))
    corr_num = _extract_first_int(correct_answer)
    if corr_num is None:
        if op == "+":
            corr_num = left + right
        elif op == "-":
            corr_num = left - right
        elif op in ("x", "X", "*"):
            corr_num = left * right
        elif op in ("÷", "/") and right != 0:
            corr_num = left // right

    if corr_num is None:
        return None

    # 1. Subtraction borrowing / smaller-from-larger bug (e.g., 42 - 17 -> 35)
    if op == "-" and 10 <= left <= 999 and 1 <= right <= 999:
        l_tens, l_ones = left // 10, left % 10
        r_tens, r_ones = right // 10, right % 10
        if l_ones < r_ones:
            smaller_from_larger = abs(l_tens - r_tens) * 10 + abs(l_ones - r_ones)
            forgot_decrement = (l_tens - r_tens) * 10 + (10 + l_ones - r_ones)
            if sub_num == smaller_from_larger:
                return {
                    "misconceptionTag": "SUBTRACTION_SMALLER_FROM_LARGER",
                    "whyItHappened": (
                        f"In {left} - {right}, the ones digit {l_ones} was subtracted from {r_ones} "
                        f"instead of borrowing 1 ten from {l_tens}0."
                    ),
                    "isolatedMicroSkill": skill_name or "2-Digit Subtraction with Regrouping",
                    "gentleHint": (
                        f"Look at the ones place first: we cannot take {r_ones} away from {l_ones} yet! "
                        f"Trade 1 ten from the tens column so {l_ones} becomes 1{l_ones}."
                    ),
                    "confidence": 0.96,
                }
            if sub_num == forgot_decrement:
                return {
                    "misconceptionTag": "SUBTRACTION_FORGOT_BORROW",
                    "whyItHappened": (
                        f"The ones place borrowed 1 ten to compute 1{l_ones} - {r_ones}, "
                        f"but the tens digit {l_tens} was not reduced by 1."
                    ),
                    "isolatedMicroSkill": skill_name or "2-Digit Subtraction with Regrouping",
                    "gentleHint": (
                        f"Nice work trading for the ones place! Now remember to count 1 less ten in the tens column."
                    ),
                    "confidence": 0.95,
                }

    # 2. Addition carry bugs (e.g., 28 + 15 -> 33 or 313)
    if op == "+" and 10 <= left <= 999 and 1 <= right <= 999:
        l_tens, l_ones = left // 10, left % 10
        r_tens, r_ones = right // 10, right % 10
        if l_ones + r_ones >= 10:
            forgot_carry = (l_tens + r_tens) * 10 + ((l_ones + r_ones) % 10)
            concatenated_carry = int(f"{l_tens + r_tens}{l_ones + r_ones}")
            if sub_num == forgot_carry:
                return {
                    "misconceptionTag": "ADDITION_FORGOT_CARRY",
                    "whyItHappened": (
                        f"In {left} + {right}, {l_ones} + {r_ones} makes {l_ones + r_ones}, "
                        "and the extra ten was not carried into the tens column."
                    ),
                    "isolatedMicroSkill": skill_name or "2-Digit Addition with Regrouping",
                    "gentleHint": (
                        f"Add the ones first: {l_ones} + {r_ones} makes a new ten! "
                        "Move that 1 ten up into the tens column before adding the tens."
                    ),
                    "confidence": 0.95,
                }
            if sub_num == concatenated_carry:
                return {
                    "misconceptionTag": "ADDITION_CARRY_CONCATENATED",
                    "whyItHappened": (
                        f"The ones sum ({l_ones + r_ones}) and tens sum ({l_tens + r_tens}) were written side by side "
                        "instead of carrying 1 ten."
                    ),
                    "isolatedMicroSkill": skill_name or "2-Digit Addition with Regrouping",
                    "gentleHint": (
                        "Only one digit fits in the ones spot! Put the extra ten in the tens column."
                    ),
                    "confidence": 0.94,
                }

    # 3. Operation confusion
    if (op == "-" and sub_num == left + right) or (op == "+" and sub_num == abs(left - right)):
        op_word = "added instead of subtracting" if op == "-" else "subtracted instead of adding"
        action_word = "take away" if op == "-" else "put together"
        return {
            "misconceptionTag": "OPERATION_CONFUSION",
            "whyItHappened": f"For {left} {op} {right}, the learner {op_word}.",
            "isolatedMicroSkill": skill_name or ("Subtraction Sign Check" if op == "-" else "Addition Sign Check"),
            "gentleHint": f"Check the math sign in the middle! That sign tells us to {action_word}.",
            "confidence": 0.93,
        }

    # 4. Digit reversal / place value shift
    if corr_num >= 10 and sub_num >= 10 and str(sub_num) == str(corr_num)[::-1]:
        return {
            "misconceptionTag": "PLACE_VALUE_DIGIT_SWAP",
            "whyItHappened": f"Tens and ones digits were swapped ({sub_num} vs {corr_num}).",
            "isolatedMicroSkill": skill_name or "Tens and Ones Place Value",
            "gentleHint": "Check which digit belongs in the tens place and which goes in the ones place.",
            "confidence": 0.90,
        }

    if sub_num == corr_num * 10 or (sub_num > 0 and corr_num == sub_num * 10):
        return {
            "misconceptionTag": "PLACE_VALUE_SHIFT",
            "whyItHappened": "Answer is off by a place value of ten.",
            "isolatedMicroSkill": skill_name or "Place Value Ones & Tens",
            "gentleHint": "Count how many tens and ones are in the number carefully.",
            "confidence": 0.88,
        }

    # 5. Counting off by one
    if abs(sub_num - corr_num) == 1:
        return {
            "misconceptionTag": "COUNTING_OFF_BY_ONE",
            "whyItHappened": f"Answer ({sub_num}) is just 1 away from the target value.",
            "isolatedMicroSkill": skill_name or "Number Line Counting Accuracy",
            "gentleHint": "You are right next to it! Use the number line and count each hop slowly by 1.",
            "confidence": 0.85,
        }

    # 6. General deterministic arithmetic hint
    return {
        "misconceptionTag": "ARITHMETIC_COMPUTATION_SLIP",
        "whyItHappened": f"Computed {sub_num} for {left} {op} {right}.",
        "isolatedMicroSkill": skill_name or "Core Arithmetic Facts",
        "gentleHint": "Let's break the numbers into tens and ones blocks and count step by step!",
        "confidence": 0.78,
    }


def _clean_word(text: Optional[str]) -> str:
    return re.sub(r"[^a-z]", "", (text or "").strip().lower())


def _diagnose_literacy(
    question_text: str,
    submitted_answer: str,
    correct_answer: str,
    skill_name: str,
) -> Optional[Dict[str, Any]]:
    sub = _clean_word(submitted_answer)
    corr = _clean_word(correct_answer)
    if not sub or not corr or len(corr) < 2 or not corr.isalpha():
        return None

    # Ignore sentence answers or multi-word options where single-word phonics doesn't apply
    if " " in (correct_answer or "").strip() and len((correct_answer or "").split()) > 2:
        return None

    # 1. b/d or p/q letter reversal
    if len(sub) == len(corr):
        diffs = [(s_ch, c_ch) for s_ch, c_ch in zip(sub, corr) if s_ch != c_ch]
        if diffs and all({a, b} == {"b", "d"} for a, b in diffs):
            return {
                "misconceptionTag": "LETTER_REVERSAL_BD",
                "whyItHappened": f"Reversed 'b' and 'd' when reading or spelling '{corr}' as '{sub}'.",
                "isolatedMicroSkill": skill_name or "Letter Discrimination b vs d",
                "gentleHint": "Check the circle and stick! Think of the word 'bed': 'b' has its belly on the right, 'd' faces left.",
                "confidence": 0.95,
            }
        if diffs and all({a, b} == {"p", "q"} for a, b in diffs):
            return {
                "misconceptionTag": "LETTER_REVERSAL_PQ",
                "whyItHappened": f"Reversed 'p' and 'q' when writing '{corr}' as '{sub}'.",
                "isolatedMicroSkill": skill_name or "Letter Discrimination p vs q",
                "gentleHint": "Look closely at which side the tail hangs down on! Trace the letter shape slowly.",
                "confidence": 0.94,
            }

    # 2. Silent-e omission (e.g., cake -> cak, kite -> kit)
    if corr.endswith("e") and len(corr) >= 4 and sub == corr[:-1]:
        return {
            "misconceptionTag": "SILENT_E_OMISSION",
            "whyItHappened": f"Dropped the silent 'e' at the end of '{corr}' (wrote '{sub}').",
            "isolatedMicroSkill": skill_name or "Magic Silent-E Long Vowels",
            "gentleHint": "Listen to the vowel sound in the middle — it says its own name! What quiet letter sits at the end to help it?",
            "confidence": 0.94,
        }

    # 3. Digraph confusion (th, ch, sh, wh, ph)
    for dg in ("th", "ch", "sh", "wh", "ph"):
        if dg in corr and dg not in sub:
            return {
                "misconceptionTag": f"DIGRAPH_CONFUSION_{dg.upper()}",
                "whyItHappened": f"Missed the two-letter team '{dg}' in '{corr}' (wrote '{sub}').",
                "isolatedMicroSkill": skill_name or f"Consonant Digraph '{dg}'",
                "gentleHint": f"Two letters work together here to make one special sound! Sound out the '{dg}' team slowly.",
                "confidence": 0.90,
            }

    # 4. Short vowel swap in CVC/short words
    vowels = set("aeiou")
    if len(sub) == len(corr) and len(corr) <= 5:
        diffs = [(s_ch, c_ch) for s_ch, c_ch in zip(sub, corr) if s_ch != c_ch]
        if len(diffs) == 1 and diffs[0][0] in vowels and diffs[0][1] in vowels:
            return {
                "misconceptionTag": "SHORT_VOWEL_SWAP",
                "whyItHappened": f"Swapped the vowel sound ('{diffs[0][0]}' instead of '{diffs[0][1]}') in '{corr}'.",
                "isolatedMicroSkill": skill_name or "Short Vowel Sound Discrimination",
                "gentleHint": "Tap out each sound on your fingers and listen carefully to the middle vowel sound!",
                "confidence": 0.89,
            }

    # 5. Adjacent letter transposition
    if len(sub) == len(corr) and sorted(sub) == sorted(corr) and sub != corr:
        return {
            "misconceptionTag": "LETTER_ORDER_TRANSPOSITION",
            "whyItHappened": f"All the right letters are here, just in a swapped order ('{sub}').",
            "isolatedMicroSkill": skill_name or "Phoneme Sequencing",
            "gentleHint": "You have the right letters! Say the word slowly from start to finish and match each sound in order.",
            "confidence": 0.86,
        }

    return None


def _blocked_result(guard: Dict[str, Any], skill_name: str) -> Dict[str, Any]:
    ROUTING_TELEMETRY.record("GUARDRAIL_BLOCKED")
    return {
        "status": "GUARDRAIL_BLOCKED",
        "reasonCode": guard["reasonCode"],
        "misconceptionTag": "GUARDRAIL_BLOCKED",
        "whyItHappened": guard["reasonCode"],
        "isolatedMicroSkill": skill_name or "Focused Practice",
        "gentleHint": guard["safeMessage"],
        "escalation": guard.get("escalation"),
        "pauseSession": bool(guard.get("pauseSession")),
        "tier": "GUARDRAIL_BLOCKED",
        "llmCalled": False,
    }


def diagnose_k3_mistake(
    question_text: str,
    submitted_answer: str,
    correct_answer: str,
    skill_name: str = "",
    age_band: str = DEFAULT_AGE_BAND,
    known_names: Optional[List[str]] = None,
    rotator: Optional[GeminiKeyRotator] = None,
) -> Dict[str, Any]:
    """
    3-Stage K-3 Misconception Diagnosis with ~80% zero-LLM deterministic + cache routing.

    The child's answer is screened for distress first; question text and the answer key are
    authored curriculum and are not.

    Names are scrubbed at egress, not before analysis: local classification sees the child's answer
    as written (a child called "Kit" writing "kit" for "kite" is still a silent-e omission), and the
    child's name is removed only from fields placed in an LLM prompt.
    """
    age_band = normalize_age_band(age_band)
    authored = (question_text, correct_answer)

    q_guard = sanitize_and_guard_input(
        question_text, known_names=None, child_scope=True, check_distress=False, authored_texts=authored)
    if q_guard["blocked"]:
        return _blocked_result(q_guard, skill_name)

    a_guard = sanitize_and_guard_input(
        submitted_answer, known_names=None, child_scope=True, check_distress=True, authored_texts=authored)
    if a_guard["blocked"]:
        return _blocked_result(a_guard, skill_name)

    safe_q = q_guard["sanitizedText"]
    safe_sub = a_guard["sanitizedText"]
    safe_corr = (correct_answer or "").strip()  # local only: grading and spoiler checks need the real key
    safe_skill = (skill_name or "").strip()

    cache_key = (
        RULES_VERSION,
        safe_skill.lower(),
        safe_q.lower(),
        safe_sub.lower(),
        safe_corr.lower(),
        age_band,
    )
    cached = _cache_get(cache_key)
    if cached is not None:
        cached["tier"] = "TIER_0_CACHE"
        cached["llmCalled"] = False
        ROUTING_TELEMETRY.record("TIER_0_CACHE")
        return cached

    # Tier 0 Deterministic K-3 Classifiers
    diag = _diagnose_arithmetic(safe_q, safe_sub, safe_corr, safe_skill)
    if diag is None:
        diag = _diagnose_literacy(safe_q, safe_sub, safe_corr, safe_skill)

    if diag is not None:
        checked_hint = validate_child_output(
            diag["gentleHint"],
            mode="HINT",
            correct_answer=safe_corr,
            age_band=age_band,
        )
        result = {
            "status": "OK",
            "misconceptionTag": diag["misconceptionTag"],
            "whyItHappened": diag["whyItHappened"],
            "isolatedMicroSkill": diag["isolatedMicroSkill"],
            "gentleHint": checked_hint["text"],
            "confidence": diag["confidence"],
            "tier": "TIER_0_DETERMINISTIC",
            "llmCalled": False,
        }
        _cache_put(cache_key, result)
        ROUTING_TELEMETRY.record("TIER_0_DETERMINISTIC")
        return result

    # Tier 1 Gemini fallback ONLY for novel errors when configured
    active_rotator = rotator or GeminiKeyRotator()
    if active_rotator.is_configured():
        # Egress boundary: every field that leaves the process is PII-scrubbed and delimiter-escaped.
        prompt_skill = prompt_safe(safe_skill, known_names, authored) or "Early Learning"
        prompt_corr = prompt_safe(safe_corr, known_names, authored)
        prompt_q = prompt_safe(safe_q, known_names, authored)
        prompt_sub = prompt_safe(safe_sub, known_names, authored)
        prompt = (
            f"You are a warm, patient 1-on-1 tutor for a child aged {age_band}.\n"
            "Analyze the child's mistake and give ONE short, encouraging hint WITHOUT revealing the final answer.\n"
            "Use short sentences and simple words a young child can read.\n"
            'Return ONLY JSON: {"misconceptionTag":"SHORT_CODE","whyItHappened":"1 sentence for parent","isolatedMicroSkill":"skill","gentleHint":"1-2 short sentences for child"}\n\n'
            f"Skill: {prompt_skill}\n"
            f"Question: {prompt_q}\n"
            f"Child Answer: {prompt_sub}\n"
            f"Target Answer (DO NOT REVEAL): {prompt_corr}\n"
        )
        try:
            raw = active_rotator.generate_content(prompt)
            cleaned_raw = re.sub(r"^```(?:json)?\s*|\s*```$", "", (raw or "").strip(), flags=re.MULTILINE)
            parsed = json.loads(cleaned_raw)
            if isinstance(parsed, dict) and parsed.get("gentleHint"):
                checked_hint = validate_child_output(
                    str(parsed.get("gentleHint")),
                    mode="HINT",
                    correct_answer=safe_corr,
                    age_band=age_band,
                    enforce_reading_level=True,  # model output is held to the band's reading level
                )
                micro_skill = str(parsed.get("isolatedMicroSkill") or safe_skill or "Core Skill")[:120]
                if answer_leaks(micro_skill, safe_corr):
                    micro_skill = safe_skill or "Core Skill"  # shown to the child: must not carry the answer
                result = {
                    "status": "OK",
                    "misconceptionTag": str(parsed.get("misconceptionTag") or "NOVEL_CONCEPT_GAP")[:80],
                    "whyItHappened": str(parsed.get("whyItHappened") or "Needs guided practice on this concept."),
                    "isolatedMicroSkill": micro_skill,
                    "gentleHint": checked_hint["text"],
                    "confidence": 0.80,
                    "tier": "TIER_1_GEMINI",
                    "llmCalled": True,
                }
                _cache_put(cache_key, result)
                ROUTING_TELEMETRY.record("TIER_1_GEMINI")
                return result
        except Exception:
            pass

    # Safe deterministic fallback when LLM is disabled/unavailable
    checked_hint = validate_child_output(
        "Good try! Break this question into smaller pieces and check each step slowly.",
        mode="HINT",
        correct_answer=safe_corr,
        age_band=age_band,
    )
    result = {
        "status": "OK",
        "misconceptionTag": "CONCEPT_PRACTICE_NEEDED",
        "whyItHappened": f"Submitted '{safe_sub}' instead of the expected response for '{safe_skill or 'this skill'}'.",
        "isolatedMicroSkill": safe_skill or "Foundational Skill Practice",
        "gentleHint": checked_hint["text"],
        "confidence": 0.65,
        "tier": "TIER_0_DETERMINISTIC",
        "llmCalled": False,
    }
    _cache_put(cache_key, result)
    ROUTING_TELEMETRY.record("TIER_0_DETERMINISTIC")
    return result
