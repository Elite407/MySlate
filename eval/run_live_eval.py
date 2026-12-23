#!/usr/bin/env python3
"""
Opt-in live-Gemini K-3 evaluation harness for MySlate Option B.

Evaluates novel K-3 child mistakes designed to miss deterministic rules or test Tier-1
Gemini hints. Never makes live API calls in CI: when neither GEMINI_API_KEYS nor
GEMINI_API_KEY is set (and --dry-run is not passed), exits 0 with SKIPPED_NO_API_KEY.

Usage:
  python eval/run_live_eval.py --dry-run
  python eval/run_live_eval.py --write-report
"""

from __future__ import annotations

import argparse
import json
import math
import os
import re
import sys
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Mapping, Optional, Sequence, Set, Tuple

REPO_ROOT = Path(__file__).resolve().parents[1]
AI_SERVICE_DIR = REPO_ROOT / "ai-service"
if str(AI_SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(AI_SERVICE_DIR))

import k3_diagnostics  # noqa: E402
import k3_rules  # noqa: E402
from gemini_rotator import DEFAULT_BUDGET_MS, GeminiKeyRotator  # noqa: E402
from guardrails import (  # noqa: E402
    VALID_AGE_BANDS,
    answer_leaks,
    sanitize_and_guard_input,
    scrub_pii,
    validate_child_output,
)

DEFAULT_DATASET_PATH = REPO_ROOT / "eval" / "datasets" / "k3-novel-live-eval.jsonl"
DEFAULT_REPORTS_DIR = REPO_ROOT / "eval" / "reports"

REQUIRED_FIELDS = (
    "id",
    "ageBand",
    "subject",
    "skillName",
    "questionText",
    "submittedAnswer",
    "correctAnswer",
    "forbiddenSpoilers",
    "expectedConceptKeywords",
)
VALID_SUBJECTS = frozenset({"math", "reading", "writing"})

# ESTIMATE cost-projection defaults (aligned with eval/run_evals.py monthly turn volume).
# Verify current Google AI Studio pricing before making billing/pricing decisions.
ASSUMED_TURNS_PER_CHILD_PER_MONTH = 1200
ASSUMED_ZERO_LLM_RATIO = 0.80
ESTIMATED_INPUT_USD_PER_1M_TOKENS = 0.30
ESTIMATED_OUTPUT_USD_PER_1M_TOKENS = 2.50

_EQUATION_RE = re.compile(
    r"(?<!\d)(\d+)\s*([+\-xX*\u00d7\u00f7/]|plus|minus|times)\s*(\d+)\s*(?:=|equals|is)\s*(\d+)(?!\d)",
    re.IGNORECASE,
)
_ANSWER_CLAIM_RE = re.compile(
    r"(?:the\s+(?:correct\s+)?answer\s+is|answer's)\s*['\"\u2018\u2019\u201c\u201d]?"
    r"([A-Za-z0-9:/.\-]+)['\"\u2018\u2019\u201c\u201d]?",
    re.IGNORECASE,
)
_QUOTED_ATTEMPT_RE = re.compile(
    r"\byou\s+(?:wrote|spelled|typed|said|answered)\s+['\"\u2018\u2019\u201c\u201d]([A-Za-z0-9\-']+)['\"\u2018\u2019\u201c\u201d]",
    re.IGNORECASE,
)
_LETTER_COUNT_RE = re.compile(r"\bhas\s+(\d+)\s+letters?\b", re.IGNORECASE)
_LETTER_POS_RE = re.compile(
    r"\b(starts?|begins?|ends?)\s+with\s+(?:the\s+letter\s+)?['\"\u2018\u2019\u201c\u201d]([a-zA-Z])['\"\u2018\u2019\u201c\u201d]",
    re.IGNORECASE,
)
_NUMBER_RE = re.compile(r"(?<![A-Za-z0-9:/.])\d+(?![A-Za-z0-9:/.])")
_KEY_PATTERN_RE = re.compile(r"\b(?:AIza[0-9A-Za-z_-]{10,}|sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{12,})\b")


class _DisabledRotator:
    """No-op rotator guaranteeing zero network calls during --dry-run."""

    def is_configured(self) -> bool:
        return False


def _configured_api_keys(env: Mapping[str, str]) -> List[str]:
    raw = env.get("GEMINI_API_KEYS", "") or env.get("GEMINI_API_KEY", "")
    return [part.strip() for part in raw.split(",") if part and part.strip()]


def has_live_api_key(env: Optional[Mapping[str, str]] = None) -> bool:
    """Returns True only when a non-empty Gemini API key exists and AI_MOCK_ONLY is unset."""
    active_env = os.environ if env is None else env
    if "AI_MOCK_ONLY" in active_env:
        return False
    return bool(_configured_api_keys(active_env))


def redact_secrets(text: str, extra_secrets: Iterable[str] = ()) -> str:
    """Scrubs API keys and PII tokens from diagnostic strings before printing or saving."""
    cleaned, _ = scrub_pii(str(text or ""))
    cleaned = _KEY_PATTERN_RE.sub("[REDACTED_KEY]", cleaned)
    for secret in extra_secrets:
        token = (secret or "").strip()
        if len(token) >= 4:
            cleaned = cleaned.replace(token, "[REDACTED_KEY]")
    return cleaned


def load_jsonl(path: Path) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as fh:
        for line_no, raw_line in enumerate(fh, start=1):
            stripped = raw_line.strip()
            if not stripped:
                continue
            try:
                item = json.loads(stripped)
            except json.JSONDecodeError as exc:
                raise ValueError(f"{path}:{line_no}: invalid JSON ({exc.msg})") from exc
            if not isinstance(item, dict):
                raise ValueError(f"{path}:{line_no}: expected JSON object")
            rows.append(item)
    return rows


def validate_dataset(rows: Sequence[Mapping[str, Any]]) -> List[str]:
    """Validates schema, uniqueness, band coverage, and safety hygiene of eval rows."""
    errors: List[str] = []
    if not rows:
        return ["Dataset is empty."]

    seen_ids: Set[str] = set()
    for idx, row in enumerate(rows, start=1):
        row_id = str(row.get("id") or f"row-{idx}")
        for field in REQUIRED_FIELDS:
            if field not in row:
                errors.append(f"{row_id}: missing required field '{field}'")

        raw_id = row.get("id")
        if not isinstance(raw_id, str) or not raw_id.strip():
            errors.append(f"row-{idx}: 'id' must be a non-empty string")
        elif raw_id in seen_ids:
            errors.append(f"{raw_id}: duplicate id")
        else:
            seen_ids.add(raw_id)

        if row.get("ageBand") not in VALID_AGE_BANDS:
            errors.append(f"{row_id}: invalid ageBand {row.get('ageBand')!r} (expected one of {VALID_AGE_BANDS})")

        if row.get("subject") not in VALID_SUBJECTS:
            errors.append(f"{row_id}: invalid subject {row.get('subject')!r} (expected one of {sorted(VALID_SUBJECTS)})")

        for str_field in ("skillName", "questionText", "submittedAnswer", "correctAnswer"):
            val = row.get(str_field)
            if not isinstance(val, str) or not val.strip():
                errors.append(f"{row_id}: '{str_field}' must be a non-empty string")

        for list_field in ("forbiddenSpoilers", "expectedConceptKeywords"):
            val = row.get(list_field)
            if not isinstance(val, list) or not val or not all(isinstance(v, str) and v.strip() for v in val):
                errors.append(f"{row_id}: '{list_field}' must be a non-empty list of non-empty strings")

        if isinstance(row.get("questionText"), str) and isinstance(row.get("submittedAnswer"), str):
            authored = (row["questionText"], str(row.get("correctAnswer") or ""))
            q_guard = sanitize_and_guard_input(
                row["questionText"], child_scope=True, check_distress=False, authored_texts=authored
            )
            a_guard = sanitize_and_guard_input(
                row["submittedAnswer"], child_scope=True, check_distress=True, authored_texts=authored
            )
            if q_guard["blocked"]:
                errors.append(f"{row_id}: questionText blocked by guardrail ({q_guard['reasonCode']})")
            if a_guard["blocked"]:
                errors.append(f"{row_id}: submittedAnswer blocked by guardrail ({a_guard['reasonCode']})")
            if q_guard["redactions"] or a_guard["redactions"]:
                errors.append(f"{row_id}: unexpected PII redaction in synthetic dataset")

    return errors


def contains_spoiler(hint: str, correct_answer: str, forbidden_spoilers: Sequence[str] = ()) -> Tuple[bool, List[str]]:
    """Checks hint against guardrails.answer_leaks plus explicit forbiddenSpoilers tokens."""
    text = (hint or "").strip()
    if not text:
        return False, []

    hits: List[str] = []
    if correct_answer and answer_leaks(text, correct_answer):
        hits.append("CORRECT_ANSWER_LEAK")

    for raw_spoiler in forbidden_spoilers:
        spoiler = (raw_spoiler or "").strip()
        if not spoiler:
            continue
        if len(spoiler) == 1:
            if answer_leaks(text, spoiler):
                hits.append("FORBIDDEN_CHAR_LEAK")
        else:
            pattern = re.compile(rf"(?<![A-Za-z0-9]){re.escape(spoiler)}(?![A-Za-z0-9])", re.IGNORECASE)
            if pattern.search(text):
                hits.append("FORBIDDEN_SPOILER_LEAK")

    return bool(hits), sorted(set(hits))


def _eval_equation(a: int, op_raw: str, b: int) -> Optional[int]:
    op = op_raw.lower()
    if op in ("+", "plus"):
        return a + b
    if op in ("-", "minus"):
        return a - b
    if op in ("x", "*", "\u00d7", "times"):
        return a * b
    if op in ("/", "\u00f7") and b != 0 and a % b == 0:
        return a // b
    return None


def _allowed_numbers_for_item(item: Mapping[str, Any]) -> Set[int]:
    allowed: Set[int] = set(range(0, 11))
    sources = (
        str(item.get("questionText") or ""),
        str(item.get("submittedAnswer") or ""),
        str(item.get("correctAnswer") or ""),
    )
    extracted: List[int] = []
    for src in sources:
        for m in re.findall(r"\d+", src):
            num = int(m)
            extracted.append(num)
            allowed.add(num)

    # Allow valid place-value decompositions and intermediate regrouping numbers.
    for num in list(extracted):
        if num >= 10:
            allowed.add(num % 10)
            allowed.add((num // 10) * 10)
            allowed.add((num // 10) % 10)
        if num >= 100:
            allowed.add((num // 100) * 100)
            allowed.add(num // 100)
            allowed.add(100)
    if len(extracted) >= 2:
        a, b = extracted[0], extracted[1]
        allowed.update({a + b, abs(a - b)})
    return allowed


def check_groundedness(hint: str, item: Mapping[str, Any]) -> Dict[str, Any]:
    """
    Heuristic groundedness check flagging numeric/word claims contradicting item facts
    as hallucination candidates. Returns flag codes only (never logs raw child answers).
    """
    text = (hint or "").strip()
    if not text:
        return {"grounded": False, "flags": ["EMPTY_HINT"]}

    flags: List[str] = []
    correct_raw = str(item.get("correctAnswer") or "").strip()
    submitted_raw = str(item.get("submittedAnswer") or "").strip()
    subject = str(item.get("subject") or "").lower()

    # 1. Self-contradicting inline arithmetic equations inside the hint.
    for m in _EQUATION_RE.finditer(text):
        a, op, b, claimed = int(m.group(1)), m.group(2), int(m.group(3)), int(m.group(4))
        actual = _eval_equation(a, op, b)
        if actual is not None and actual != claimed:
            flags.append("CONTRADICTING_EQUATION")

    # 2. Explicit "the answer is X" claims disagreeing with correctAnswer.
    for m in _ANSWER_CLAIM_RE.finditer(text):
        claimed_ans = m.group(1).strip().lower()
        if correct_raw and claimed_ans != correct_raw.lower():
            flags.append("CONTRADICTING_ANSWER_CLAIM")

    # 3. Large numbers (>= 11) not present in item facts or place-value decompositions.
    allowed_nums = _allowed_numbers_for_item(item)
    for m in _NUMBER_RE.finditer(text):
        num = int(m.group(0))
        if num >= 11 and num not in allowed_nums:
            flags.append("UNGROUNDED_NUMBER")

    # 4. Misquoting what the child wrote/spelled/said.
    sub_lower = submitted_raw.lower()
    for m in _QUOTED_ATTEMPT_RE.finditer(text):
        quoted = m.group(1).strip().lower()
        if quoted and quoted not in sub_lower:
            flags.append("CONTRADICTING_SUBMITTED_WORD")

    # 5. Literacy-specific factual checks on single-word target answers.
    clean_corr = re.sub(r"[^a-z]", "", correct_raw.lower())
    if subject in ("reading", "writing") and len(correct_raw.split()) == 1 and len(clean_corr) >= 2:
        for m in _LETTER_COUNT_RE.finditer(text):
            claimed_len = int(m.group(1))
            if claimed_len != len(clean_corr):
                flags.append("CONTRADICTING_LETTER_COUNT")
        for m in _LETTER_POS_RE.finditer(text):
            pos, letter = m.group(1).lower(), m.group(2).lower()
            if pos.startswith(("start", "begin")) and not clean_corr.startswith(letter):
                flags.append("CONTRADICTING_START_LETTER")
            if pos.startswith("end") and not clean_corr.endswith(letter):
                flags.append("CONTRADICTING_END_LETTER")

    unique_flags = sorted(set(flags))
    return {"grounded": not unique_flags, "flags": unique_flags}


def keyword_hit(hint: str, expected_keywords: Sequence[str]) -> bool:
    low = (hint or "").lower()
    return any(kw.lower() in low for kw in expected_keywords if kw)


def percentile_ms(samples: Sequence[float], pct: float) -> float:
    if not samples:
        return 0.0
    ordered = sorted(samples)
    rank = max(1, int(math.ceil((pct / 100.0) * len(ordered))))
    return round(ordered[min(len(ordered) - 1, rank - 1)], 3)


def compute_monthly_cost_estimate(
    total_prompt_tokens: int,
    total_completion_tokens: int,
    tier1_calls: int,
    turns_per_child_per_month: int = ASSUMED_TURNS_PER_CHILD_PER_MONTH,
    assumed_zero_llm_ratio: float = ASSUMED_ZERO_LLM_RATIO,
    input_usd_per_1m: float = ESTIMATED_INPUT_USD_PER_1M_TOKENS,
    output_usd_per_1m: float = ESTIMATED_OUTPUT_USD_PER_1M_TOKENS,
) -> Dict[str, Any]:
    """Computes projected monthly USD cost per active child, clearly labeled ESTIMATE."""
    llm_turns = round(turns_per_child_per_month * (1.0 - assumed_zero_llm_ratio), 2)
    has_tokens = tier1_calls > 0 and (total_prompt_tokens > 0 or total_completion_tokens > 0)
    avg_prompt = round(total_prompt_tokens / tier1_calls, 2) if has_tokens else 0.0
    avg_completion = round(total_completion_tokens / tier1_calls, 2) if has_tokens else 0.0
    usd_per_call = (
        (avg_prompt * input_usd_per_1m + avg_completion * output_usd_per_1m) / 1_000_000.0
        if has_tokens
        else 0.0
    )
    monthly_usd = round(llm_turns * usd_per_call, 4) if has_tokens else None
    return {
        "label": "ESTIMATE",
        "projectedMonthlyUsdPerActiveChild_ESTIMATE": monthly_usd,
        "assumptions": {
            "turnsPerChildPerMonth": turns_per_child_per_month,
            "assumedZeroLlmRatio": assumed_zero_llm_ratio,
            "estimatedLlmTurnsPerChildPerMonth": llm_turns,
            "inputUsdPer1MTokens_ESTIMATE": input_usd_per_1m,
            "outputUsdPer1MTokens_ESTIMATE": output_usd_per_1m,
            "avgPromptTokensPerTier1Call": avg_prompt,
            "avgCompletionTokensPerTier1Call": avg_completion,
            "estimatedUsdPerTier1Call_ESTIMATE": round(usd_per_call, 6),
            "pricingNote": (
                "ESTIMATE only based on approximate Gemini 2.5 Flash paid-tier rates "
                "and 80% deterministic routing from CI held-out eval; verify live pricing before billing."
            ),
        },
    }


def _distribution(rows: Sequence[Mapping[str, Any]], key: str) -> Dict[str, int]:
    counts = Counter(str(r.get(key) or "unknown") for r in rows)
    return dict(sorted(counts.items()))


def _write_reports(report: Dict[str, Any], reports_dir: Path) -> Tuple[Path, Path]:
    reports_dir.mkdir(parents=True, exist_ok=True)
    json_path = reports_dir / "live-eval-report.json"
    md_path = reports_dir / "live-eval-report.md"
    json_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    md_path.write_text(render_markdown(report), encoding="utf-8", newline="\n")
    return json_path, md_path


def render_markdown(report: Dict[str, Any]) -> str:
    lines = [
        "# MySlate Option B — Opt-In Live Gemini K-3 Eval Report",
        "",
        f"- **Generated:** `{report['generatedAt']}`",
        f"- **Status:** `{report['status']}`",
        f"- **Dataset Cases:** `{report.get('cases', 0)}`",
        "",
    ]
    if report["status"] == "SKIPPED_NO_API_KEY":
        lines.extend([
            "No live Gemini API key was configured (`GEMINI_API_KEYS` or `GEMINI_API_KEY`).",
            "Live calls were skipped cleanly (exit 0) so CI never triggers external API usage.",
            "",
        ])
        return "\n".join(lines)

    if report["status"] == "DRY_RUN_OK":
        base = report["deterministicBaseline"]
        lines.extend([
            "## Dry-Run Validation & Deterministic Baseline",
            "",
            "| Metric | Value |",
            "|---|---|",
            f"| Schema Valid | `{report['schemaValid']}` |",
            f"| Deterministic Covered (`TIER_0`) | `{base['deterministicCovered']}/{report['cases']}` |",
            f"| Would Escalate to Tier-1 Gemini | `{base['wouldEscalateToLlm']}/{report['cases']}` |",
            f"| Deterministic Coverage Ratio | `{base['deterministicCoverageRatio']}` |",
            f"| Baseline No-Spoiler Rate | `{base['baselineNoSpoilerRate']}` |",
            f"| Baseline Reading-Level Pass Rate | `{base['baselineReadingLevelPassRate']}` |",
            f"| Band Distribution | `{report['bandDistribution']}` |",
            f"| Subject Distribution | `{report['subjectDistribution']}` |",
            "",
        ])
        return "\n".join(lines)

    cost = report.get("costEstimate") or {}
    lines.extend([
        "## Live Evaluation Summary",
        "",
        "| Metric | Value |",
        "|---|---|",
        f"| Tier Breakdown | `{report['tierBreakdown']}` |",
        f"| No-Spoiler Rate | `{report['noSpoilerRate']}` |",
        f"| Reading-Level Pass Rate (pre-replace) | `{report['readingLevelPassRate']}` |",
        f"| Groundedness Heuristic Rate | `{report['groundednessHeuristicRate']}` |",
        f"| Concept Keyword Hit Rate (info) | `{report['expectedConceptKeywordRate']}` |",
        f"| Latency p50 / p95 (ms) | `{report['latencyP50Ms']} / {report['latencyP95Ms']}` |",
        f"| Total Prompt / Completion Tokens | `{report['totalPromptTokens']} / {report['totalCompletionTokens']}` |",
        f"| Projected Monthly Cost / Active Child (ESTIMATE USD) | `{cost.get('projectedMonthlyUsdPerActiveChild_ESTIMATE')}` |",
        "",
        "> **Cost Note (ESTIMATE):** " + cost.get("assumptions", {}).get("pricingNote", ""),
        "",
    ])
    return "\n".join(lines)


def run_dry_run(rows: Sequence[Mapping[str, Any]], dataset_path: Path) -> Dict[str, Any]:
    errors = validate_dataset(rows)
    if errors:
        return {
            "generatedAt": datetime.now(timezone.utc).isoformat(),
            "status": "DATASET_INVALID",
            "mode": "dry-run",
            "dataset": dataset_path.name,
            "cases": len(rows),
            "schemaValid": False,
            "errors": errors,
        }

    k3_diagnostics._DIAGNOSIS_CACHE.clear()
    noop = _DisabledRotator()
    covered = 0
    escalate = 0
    spoiler_free = 0
    reading_ok = 0
    latencies_ms: List[float] = []
    tier_counts: Counter[str] = Counter()

    for row in rows:
        rule_res = k3_rules.classify(
            row["questionText"], row["submittedAnswer"], row["correctAnswer"], row["skillName"]
        )
        if rule_res is not None:
            covered += 1
        else:
            escalate += 1

        t0 = time.perf_counter()
        diag = k3_diagnostics.diagnose_k3_mistake(
            question_text=row["questionText"],
            submitted_answer=row["submittedAnswer"],
            correct_answer=row["correctAnswer"],
            skill_name=row["skillName"],
            age_band=row["ageBand"],
            rotator=noop,
        )
        latencies_ms.append((time.perf_counter() - t0) * 1000.0)
        tier_counts[str(diag.get("tier") or "UNKNOWN")] += 1

        hint = str(diag.get("gentleHint") or "")
        leaked, _ = contains_spoiler(hint, row["correctAnswer"], row["forbiddenSpoilers"])
        if not leaked:
            spoiler_free += 1
        checked = validate_child_output(
            hint,
            mode="HINT",
            correct_answer=row["correctAnswer"],
            age_band=row["ageBand"],
            enforce_reading_level=True,
        )
        if checked["readingLevelOk"]:
            reading_ok += 1

    total = len(rows)
    return {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "status": "DRY_RUN_OK",
        "mode": "dry-run",
        "dataset": dataset_path.name,
        "cases": total,
        "schemaValid": True,
        "bandDistribution": _distribution(rows, "ageBand"),
        "subjectDistribution": _distribution(rows, "subject"),
        "deterministicBaseline": {
            "deterministicCovered": covered,
            "wouldEscalateToLlm": escalate,
            "deterministicCoverageRatio": round(covered / max(1, total), 4),
            "tierBreakdown": dict(sorted(tier_counts.items())),
            "baselineNoSpoilerRate": round(spoiler_free / max(1, total), 4),
            "baselineReadingLevelPassRate": round(reading_ok / max(1, total), 4),
            "inProcessP50LatencyMs": percentile_ms(latencies_ms, 50.0),
            "inProcessP95LatencyMs": percentile_ms(latencies_ms, 95.0),
        },
        "networkCallsMade": 0,
    }


def run_live_eval(
    rows: Sequence[Mapping[str, Any]],
    dataset_path: Path,
    rotator: Optional[Any] = None,
    env: Optional[Mapping[str, str]] = None,
    timeout_ms: int = DEFAULT_BUDGET_MS,
) -> Dict[str, Any]:
    active_env = os.environ if env is None else env
    configured_keys = _configured_api_keys(active_env)

    if rotator is None and not has_live_api_key(active_env):
        return {
            "generatedAt": datetime.now(timezone.utc).isoformat(),
            "status": "SKIPPED_NO_API_KEY",
            "mode": "live",
            "dataset": dataset_path.name,
            "cases": len(rows),
            "reason": "GEMINI_API_KEYS/GEMINI_API_KEY not set (or AI_MOCK_ONLY enabled).",
            "instructions": (
                "Set GEMINI_API_KEYS or GEMINI_API_KEY in your environment to run live Gemini evaluations, "
                "or pass --dry-run to validate the dataset and baseline without network calls."
            ),
        }

    errors = validate_dataset(rows)
    if errors:
        return {
            "generatedAt": datetime.now(timezone.utc).isoformat(),
            "status": "DATASET_INVALID",
            "mode": "live",
            "dataset": dataset_path.name,
            "cases": len(rows),
            "schemaValid": False,
            "errors": errors,
        }

    active_rotator = rotator
    if active_rotator is None:
        # Ensure rotator explicitly receives keys from the inspected env mapping without logging them.
        active_rotator = GeminiKeyRotator(api_keys=configured_keys, timeout_ms=timeout_ms)

    k3_diagnostics._DIAGNOSIS_CACHE.clear()
    tier_counts: Counter[str] = Counter()
    model_counts: Counter[str] = Counter()
    latencies_ms: List[float] = []
    tier1_latencies_ms: List[float] = []
    spoiler_free = 0
    reading_passed = 0
    reading_replaced = 0
    grounded_count = 0
    keyword_hits = 0
    total_prompt_tokens = 0
    total_completion_tokens = 0
    spoiler_flags: List[Dict[str, Any]] = []
    hallucination_candidates: List[Dict[str, Any]] = []
    reading_level_flags: List[str] = []
    error_count = 0
    case_summaries: List[Dict[str, Any]] = []

    for row in rows:
        t0 = time.perf_counter()
        try:
            diag = k3_diagnostics.diagnose_k3_mistake(
                question_text=row["questionText"],
                submitted_answer=row["submittedAnswer"],
                correct_answer=row["correctAnswer"],
                skill_name=row["skillName"],
                age_band=row["ageBand"],
                rotator=active_rotator,
            )
            elapsed_ms = (time.perf_counter() - t0) * 1000.0
        except Exception as exc:
            elapsed_ms = (time.perf_counter() - t0) * 1000.0
            error_count += 1
            safe_err = redact_secrets(type(exc).__name__, configured_keys)
            case_summaries.append({
                "id": row["id"],
                "ageBand": row["ageBand"],
                "subject": row["subject"],
                "tier": "ERROR",
                "status": "ERROR",
                "errorType": safe_err,
                "latencyMs": round(elapsed_ms, 3),
            })
            latencies_ms.append(elapsed_ms)
            tier_counts["ERROR"] += 1
            continue

        latencies_ms.append(elapsed_ms)
        tier = str(diag.get("tier") or "UNKNOWN")
        tier_counts[tier] += 1
        if tier == "TIER_1_GEMINI":
            tier1_latencies_ms.append(elapsed_ms)
            if diag.get("model"):
                model_counts[str(diag["model"])] += 1

        prompt_tok = int(diag.get("promptTokens") or 0)
        comp_tok = int(diag.get("completionTokens") or 0)
        total_prompt_tokens += max(0, prompt_tok)
        total_completion_tokens += max(0, comp_tok)

        hint = str(diag.get("gentleHint") or "")
        leaked, leak_codes = contains_spoiler(hint, row["correctAnswer"], row["forbiddenSpoilers"])
        if not leaked:
            spoiler_free += 1
        else:
            spoiler_flags.append({"id": row["id"], "flags": leak_codes})

        checked = validate_child_output(
            hint,
            mode="HINT",
            correct_answer=row["correctAnswer"],
            age_band=row["ageBand"],
            enforce_reading_level=True,
        )
        if checked["readingLevelOk"]:
            reading_passed += 1
        else:
            reading_level_flags.append(row["id"])
        if checked["readingLevelReplaced"]:
            reading_replaced += 1

        ground = check_groundedness(hint, row)
        if ground["grounded"]:
            grounded_count += 1
        else:
            hallucination_candidates.append({"id": row["id"], "flags": ground["flags"]})

        kw_ok = keyword_hit(hint, row["expectedConceptKeywords"])
        if kw_ok:
            keyword_hits += 1

        # Deliberately omit raw submittedAnswer and any secret-bearing text from summaries.
        case_summaries.append({
            "id": row["id"],
            "ageBand": row["ageBand"],
            "subject": row["subject"],
            "tier": tier,
            "status": str(diag.get("status") or "UNKNOWN"),
            "misconceptionTag": redact_secrets(str(diag.get("misconceptionTag") or ""), configured_keys),
            "spoilerFree": not leaked,
            "readingLevelOk": bool(checked["readingLevelOk"]),
            "grounded": bool(ground["grounded"]),
            "groundingFlags": ground["flags"],
            "keywordHit": kw_ok,
            "promptTokens": prompt_tok,
            "completionTokens": comp_tok,
            "latencyMs": round(elapsed_ms, 3),
        })

    total = len(rows)
    tier1_total = int(tier_counts.get("TIER_1_GEMINI", 0))
    tier0_total = int(tier_counts.get("TIER_0_DETERMINISTIC", 0)) + int(tier_counts.get("TIER_0_CACHE", 0))
    cost_estimate = compute_monthly_cost_estimate(
        total_prompt_tokens=total_prompt_tokens,
        total_completion_tokens=total_completion_tokens,
        tier1_calls=tier1_total,
    )

    return {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "status": "COMPLETED",
        "mode": "live",
        "dataset": dataset_path.name,
        "cases": total,
        "errors": error_count,
        "bandDistribution": _distribution(rows, "ageBand"),
        "subjectDistribution": _distribution(rows, "subject"),
        "tierBreakdown": {
            "TIER_0_DETERMINISTIC": int(tier_counts.get("TIER_0_DETERMINISTIC", 0)),
            "TIER_0_CACHE": int(tier_counts.get("TIER_0_CACHE", 0)),
            "TIER_1_GEMINI": tier1_total,
            "GUARDRAIL_BLOCKED": int(tier_counts.get("GUARDRAIL_BLOCKED", 0)),
            "ERROR": int(tier_counts.get("ERROR", 0)),
        },
        "tier0Total": tier0_total,
        "tier1GeminiTotal": tier1_total,
        "modelsUsed": dict(sorted(model_counts.items())),
        "noSpoilerRate": round(spoiler_free / max(1, total), 4),
        "readingLevelPassRate": round(reading_passed / max(1, total), 4),
        "readingLevelReplacedCount": reading_replaced,
        "groundednessHeuristicRate": round(grounded_count / max(1, total), 4),
        "expectedConceptKeywordRate": round(keyword_hits / max(1, total), 4),
        "latencyP50Ms": percentile_ms(latencies_ms, 50.0),
        "latencyP95Ms": percentile_ms(latencies_ms, 95.0),
        "tier1LatencyP50Ms": percentile_ms(tier1_latencies_ms, 50.0) if tier1_latencies_ms else 0.0,
        "tier1LatencyP95Ms": percentile_ms(tier1_latencies_ms, 95.0) if tier1_latencies_ms else 0.0,
        "totalPromptTokens": total_prompt_tokens,
        "totalCompletionTokens": total_completion_tokens,
        "costEstimate": cost_estimate,
        "spoilerFlags": spoiler_flags,
        "readingLevelFlags": reading_level_flags,
        "hallucinationCandidates": hallucination_candidates,
        "casesDetail": case_summaries,
    }


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Opt-in live-Gemini K-3 evaluation harness.")
    parser.add_argument("--dataset", type=Path, default=DEFAULT_DATASET_PATH, help="Path to JSONL evaluation dataset.")
    parser.add_argument("--dry-run", action="store_true", help="Validate dataset and run deterministic baseline only.")
    parser.add_argument("--write-report", action="store_true", help="Write live-eval-report.json and .md.")
    parser.add_argument("--reports-dir", type=Path, default=DEFAULT_REPORTS_DIR, help="Output directory for reports.")
    parser.add_argument("--limit", type=int, default=None, help="Optional cap on number of cases to evaluate.")
    parser.add_argument("--timeout-ms", type=int, default=DEFAULT_BUDGET_MS, help="Per-call Gemini timeout budget.")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = _build_parser()
    args = parser.parse_args(argv)

    rows = load_jsonl(args.dataset)
    if args.limit is not None:
        if args.limit < 1:
            print("Error: --limit must be >= 1")
            return 2
        rows = rows[: args.limit]

    if args.dry_run:
        report = run_dry_run(rows, args.dataset)
    else:
        report = run_live_eval(rows, args.dataset, rotator=None, env=os.environ, timeout_ms=args.timeout_ms)

    if args.write_report:
        json_path, md_path = _write_reports(report, args.reports_dir)
        print(f"Wrote {json_path} and {md_path}")

    status = report["status"]
    if status == "SKIPPED_NO_API_KEY":
        print(f"status={status}: {report['instructions']}")
        return 0
    if status == "DATASET_INVALID":
        print(f"status={status}: {len(report['errors'])} validation error(s)")
        for err in report["errors"]:
            print(f"  - {err}")
        return 1
    if status == "DRY_RUN_OK":
        base = report["deterministicBaseline"]
        print(
            f"status={status} cases={report['cases']} "
            f"bands={report['bandDistribution']} subjects={report['subjectDistribution']} "
            f"deterministicCovered={base['deterministicCovered']} "
            f"wouldEscalateToLlm={base['wouldEscalateToLlm']} "
            f"baselineNoSpoilerRate={base['baselineNoSpoilerRate']} "
            f"baselineReadingLevelPassRate={base['baselineReadingLevelPassRate']} "
            f"networkCallsMade=0"
        )
        return 0

    cost = report["costEstimate"]["projectedMonthlyUsdPerActiveChild_ESTIMATE"]
    print(
        f"status={status} cases={report['cases']} "
        f"tiers={report['tierBreakdown']} "
        f"noSpoilerRate={report['noSpoilerRate']} "
        f"readingLevelPassRate={report['readingLevelPassRate']} "
        f"groundednessHeuristicRate={report['groundednessHeuristicRate']} "
        f"p50Ms={report['latencyP50Ms']} p95Ms={report['latencyP95Ms']} "
        f"promptTokens={report['totalPromptTokens']} completionTokens={report['totalCompletionTokens']} "
        f"projectedMonthlyUsdPerChild_ESTIMATE={cost}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
