"""
Child-facing helpers on top of the K-3 diagnostic engine:
1. Misconception diagnosis
2. No-spoiler tutor hints
"""

from typing import List, Dict, Optional

from gemini_rotator import GeminiKeyRotator
from guardrails import DEFAULT_AGE_BAND, normalize_age_band, validate_child_output
from k3_diagnostics import diagnose_k3_mistake


def diagnose_adaptive_mistake(
    question_text: str,
    submitted_answer: str,
    correct_answer: str,
    skill_name: str = "",
    age_band: str = DEFAULT_AGE_BAND,
    known_names: Optional[List[str]] = None,
    rotator: Optional[GeminiKeyRotator] = None,
) -> Dict:
    """K-3 3-stage misconception diagnostic wrapper (deterministic-first + child-safe guardrails)."""
    return diagnose_k3_mistake(
        question_text=question_text,
        submitted_answer=submitted_answer,
        correct_answer=correct_answer,
        skill_name=skill_name,
        age_band=age_band,
        known_names=known_names,
        rotator=rotator,
    )


def generate_child_tutor_hint(
    question_text: str,
    submitted_answer: str = "",
    correct_answer: str = "",
    skill_name: str = "",
    age_band: str = DEFAULT_AGE_BAND,
    known_names: Optional[List[str]] = None,
    rotator: Optional[GeminiKeyRotator] = None,
) -> Dict:
    """Produces a child-safe, no-spoiler scaffolding hint using tiered routing."""
    diag = diagnose_k3_mistake(
        question_text=question_text,
        submitted_answer=submitted_answer or "?",
        correct_answer=correct_answer,
        skill_name=skill_name,
        age_band=age_band,
        known_names=known_names,
        rotator=rotator,
    )
    checked = validate_child_output(
        diag.get("gentleHint", ""),
        mode="HINT",
        correct_answer=correct_answer,
        age_band=normalize_age_band(age_band),
    )
    return {
        "status": diag.get("status", "OK"),
        "reasonCode": diag.get("reasonCode"),
        "escalation": diag.get("escalation"),
        "pauseSession": bool(diag.get("pauseSession")),
        "hint": checked["text"],
        "misconceptionTag": diag.get("misconceptionTag"),
        "isolatedMicroSkill": diag.get("isolatedMicroSkill"),
        "tier": diag.get("tier"),
        "llmCalled": diag.get("llmCalled", False),
    }
