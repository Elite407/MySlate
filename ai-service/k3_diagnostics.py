"""
K-3 Deterministic-First Misconception Diagnosis & Tiered Routing Engine (Option B Phase 3).

Targets ~80% zero-LLM local resolution across elementary arithmetic and early reading/writing
atomic skills, reserving Gemini calls only for novel/unclassified attempts.
"""

from collections import OrderedDict
import json
import logging
import os
import re
from threading import Lock
from typing import Any, Dict, List, Optional, Tuple

import k3_rules
from gemini_rotator import GeminiKeyRotator
from guardrails import (
    DEFAULT_AGE_BAND,
    answer_leaks,
    normalize_age_band,
    prompt_safe,
    sanitize_and_guard_input,
    validate_child_output,
)

logger = logging.getLogger(__name__)

TELEMETRY_REDIS_KEY = "myslate:ai:routing_telemetry"
# Gemini was needed but gave nothing usable. Counted apart, so an outage cannot look like "solved by rules".
LLM_FAILED = "LLM_FAILED"
_TIER_FIELDS = {
    "TIER_0_DETERMINISTIC": "tier0Deterministic",
    "TIER_0_CACHE": "tier0Cache",
    "TIER_1_GEMINI": "tier1Gemini",
    "GUARDRAIL_BLOCKED": "guardrailBlocked",
    LLM_FAILED: "llmFailed",
}


class RoutingTelemetry:
    """
    Routing economics counter shared across gunicorn workers via Redis when REDIS_URL
    is configured, with safe thread-local in-memory fallback when Redis is unset/down.
    """

    def __init__(self, redis_url: Optional[str] = None, redis_client: Any = None,
                 redis_key: str = TELEMETRY_REDIS_KEY) -> None:
        self._lock = Lock()
        self._redis_key = redis_key
        self._redis_url = redis_url if redis_url is not None else os.environ.get("REDIS_URL", "").strip()
        self._redis = redis_client
        self._redis_init_attempted = redis_client is not None
        self.total_requests = 0
        self.tier0_deterministic = 0
        self.tier0_cache = 0
        self.tier1_gemini = 0
        self.guardrail_blocked = 0
        self.llm_failed = 0

    def _get_redis(self) -> Any:
        if self._redis is not None:
            return self._redis
        if self._redis_init_attempted or not self._redis_url:
            return None
        with self._lock:
            if self._redis_init_attempted:
                return self._redis
            self._redis_init_attempted = True
            try:
                import redis as redis_lib
                client = redis_lib.Redis.from_url(
                    self._redis_url,
                    socket_connect_timeout=0.5,
                    socket_timeout=0.5,
                    decode_responses=True,
                )
                self._redis = client
            except Exception as exc:  # pragma: no cover - optional runtime dependency
                logger.warning("Redis telemetry disabled, falling back to memory: %s", exc)
                self._redis = None
        return self._redis

    def record(self, tier: str) -> None:
        client = self._get_redis()
        if client is not None:
            try:
                pipe = client.pipeline()
                pipe.hincrby(self._redis_key, "totalRequests", 1)
                field = _TIER_FIELDS.get(tier)
                if field:
                    pipe.hincrby(self._redis_key, field, 1)
                pipe.execute()
                return
            except Exception as exc:
                logger.warning("Redis telemetry write failed, recording in memory: %s", exc)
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
            elif tier == LLM_FAILED:
                self.llm_failed += 1

    def snapshot(self) -> Dict[str, Any]:
        client = self._get_redis()
        if client is not None:
            try:
                raw = client.hgetall(self._redis_key) or {}
                total = int(raw.get("totalRequests", raw.get(b"totalRequests", 0)) or 0)
                t0_det = int(raw.get("tier0Deterministic", raw.get(b"tier0Deterministic", 0)) or 0)
                t0_cache = int(raw.get("tier0Cache", raw.get(b"tier0Cache", 0)) or 0)
                t1_gem = int(raw.get("tier1Gemini", raw.get(b"tier1Gemini", 0)) or 0)
                blocked = int(raw.get("guardrailBlocked", raw.get(b"guardrailBlocked", 0)) or 0)
                local_hits = t0_det + t0_cache
                denom = max(1, total - blocked)
                return {
                    "backend": "redis",
                    "totalRequests": total,
                    "tier0Deterministic": t0_det,
                    "tier0Cache": t0_cache,
                    "tier1Gemini": t1_gem,
                    "guardrailBlocked": blocked,
                    "llmFailed": int(raw.get("llmFailed", raw.get(b"llmFailed", 0)) or 0),
                    "localZeroLlmRatio": round(local_hits / denom, 4) if total else 1.0,
                }
            except Exception as exc:
                logger.warning("Redis telemetry read failed, returning memory snapshot: %s", exc)
        with self._lock:
            local_hits = self.tier0_deterministic + self.tier0_cache
            denom = max(1, self.total_requests - self.guardrail_blocked)
            return {
                "backend": "memory",
                "totalRequests": self.total_requests,
                "tier0Deterministic": self.tier0_deterministic,
                "tier0Cache": self.tier0_cache,
                "tier1Gemini": self.tier1_gemini,
                "guardrailBlocked": self.guardrail_blocked,
                "llmFailed": self.llm_failed,
                "localZeroLlmRatio": round(local_hits / denom, 4) if self.total_requests else 1.0,
            }


# Bump PROMPT_VERSION whenever the Tier-1 prompt or output guardrails change. The rule table's version
# and checksum are part of the key too, so editing k3-misconception-rules.v1.json can never leave hints
# from an older revision being served for the life of the process.
PROMPT_VERSION = "k3-prompt-v4"
RULES_VERSION = f"{k3_rules.RULES_VERSION}+{k3_rules.RULES_SHA256[:12]}+{PROMPT_VERSION}"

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


_ROTATOR_LOCK = Lock()
_shared_rotator: Optional[GeminiKeyRotator] = None
_shared_rotator_keys: Optional[Tuple[str, str]] = None


def _default_rotator() -> GeminiKeyRotator:
    """One rotator per process, so keys really take turns and connections to Gemini are reused."""
    global _shared_rotator, _shared_rotator_keys
    keys = (os.environ.get("GEMINI_API_KEYS", ""), os.environ.get("GEMINI_API_KEY", ""))
    with _ROTATOR_LOCK:
        if _shared_rotator is None or keys != _shared_rotator_keys:
            _shared_rotator, _shared_rotator_keys = GeminiKeyRotator(), keys
        return _shared_rotator


def _child_safe_probe(probe: Dict[str, Any], age_band: str) -> Dict[str, Any]:
    """The probe's question goes to the child; its answer key and resolution hints are checked like any hint."""
    candidates = {}
    for tag, cand in probe["candidates"].items():
        hint = validate_child_output(cand["childHint"], mode="HINT", correct_answer=probe["correctAnswer"],
                                     age_band=age_band)["text"]
        candidates[tag] = dict(cand, childHint=hint)
    return {"questionText": probe["questionText"], "correctAnswer": probe["correctAnswer"], "candidates": candidates}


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

    # Tier 0 Deterministic K-3 Classifiers (shared rule table + column simulators)
    diag = k3_rules.classify(safe_q, safe_sub, safe_corr, safe_skill)

    if diag is not None and diag["status"] == "CORRECT":
        # 4.2: a right answer is never a misconception. /tutor/hint is called mid-problem, where the child's
        # working value is often already correct.
        result = {
            "status": "CORRECT",
            "misconceptionTag": None,
            "whyItHappened": "",
            "isolatedMicroSkill": safe_skill or "",
            "gentleHint": "",
            "confidence": 1.0,
            "rulesVersion": k3_rules.RULES_VERSION,
            "tier": "TIER_0_DETERMINISTIC",
            "llmCalled": False,
        }
        _cache_put(cache_key, result)
        ROUTING_TELEMETRY.record("TIER_0_DETERMINISTIC")
        return result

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
            "rulesVersion": k3_rules.RULES_VERSION,
            "tier": "TIER_0_DETERMINISTIC",
            "llmCalled": False,
        }
        if diag.get("probe"):
            result["probe"] = _child_safe_probe(diag["probe"], age_band)
        _cache_put(cache_key, result)
        ROUTING_TELEMETRY.record("TIER_0_DETERMINISTIC")
        return result

    # Tier 1 Gemini fallback ONLY for novel errors when configured
    active_rotator = rotator or _default_rotator()
    llm_failed = False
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
            f"misconceptionTag must be one of: {', '.join(k3_rules.MODEL_TAGS)}. If none fits, use {k3_rules.NOVEL_TAG}.\n"
            'Return ONLY JSON: {"misconceptionTag":"ONE_OF_THE_LIST","whyItHappened":"1 sentence for parent","isolatedMicroSkill":"skill","gentleHint":"1-2 short sentences for child"}\n\n'
            f"Skill: {prompt_skill}\n"
            f"Question: {prompt_q}\n"
            f"Child Answer: {prompt_sub}\n"
            f"Target Answer (DO NOT REVEAL): {prompt_corr}\n"
        )
        try:
            usage: Dict[str, Any] = {"promptTokens": 0, "completionTokens": 0, "model": None}
            if hasattr(active_rotator, "generate_content_with_usage"):
                raw, reported = active_rotator.generate_content_with_usage(prompt)
                if isinstance(reported, dict):
                    usage = reported
            else:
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
                tag = str(parsed.get("misconceptionTag") or "").strip().upper()
                result = {
                    "status": "OK",
                    "misconceptionTag": tag if tag in k3_rules.MODEL_TAGS else k3_rules.NOVEL_TAG,
                    "whyItHappened": str(parsed.get("whyItHappened") or "Needs guided practice on this concept."),
                    "isolatedMicroSkill": micro_skill,
                    "gentleHint": checked_hint["text"],
                    "confidence": 0.80,
                    "tier": "TIER_1_GEMINI",
                    "llmCalled": True,
                    "promptTokens": int(usage.get("promptTokens") or 0),
                    "completionTokens": int(usage.get("completionTokens") or 0),
                    "model": usage.get("model"),
                }
                _cache_put(cache_key, result)
                ROUTING_TELEMETRY.record("TIER_1_GEMINI")
                return result
            logger.warning("Gemini gave no usable hint; using the general one")
        except Exception as exc:
            # The type only: a message could repeat the prompt, and so the child's words.
            logger.warning("Gemini failed (%s); using the general hint", type(exc).__name__)
        llm_failed = True

    # Safe deterministic fallback when LLM is disabled/unavailable
    fb = k3_rules.fallback(safe_sub, safe_skill)
    checked_hint = validate_child_output(
        fb["gentleHint"],
        mode="HINT",
        correct_answer=safe_corr,
        age_band=age_band,
    )
    result = {
        "status": "OK",
        "misconceptionTag": fb["misconceptionTag"],
        "whyItHappened": fb["whyItHappened"],
        "isolatedMicroSkill": fb["isolatedMicroSkill"],
        "gentleHint": checked_hint["text"],
        "confidence": fb["confidence"],
        "rulesVersion": k3_rules.RULES_VERSION,
        "tier": "TIER_0_DETERMINISTIC",
        "llmCalled": False,
    }
    if llm_failed:
        # Not cached: the next child with this mistake should get a real try.
        ROUTING_TELEMETRY.record(LLM_FAILED)
        return result
    _cache_put(cache_key, result)
    ROUTING_TELEMETRY.record("TIER_0_DETERMINISTIC")
    return result
