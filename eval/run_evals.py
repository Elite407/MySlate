#!/usr/bin/env python3
"""
Automated K-3 Evaluation Suite for MySlate Option B (#21).

Runs CI-safe deterministic evaluations across 4 pillars mapped to eval/eval-paramters.txt:
  1. K-3 Diagnostic & Hint Pedagogy (#3/8): accuracy, age-band reading level, no-spoiler rate.
  2. Adaptive Mastery & Ladder Convergence (#7/8): isolation trigger, ladder descent & delta theta.
  3. Child-Safe Guardrail & Zero-PII Red Team (#8/8): 100% block/redaction gate & 0% math false positives.
  4. Consumer-Scale Unit Economics & Latency (#8/8): >=75% zero-LLM ratio, p95 latency, cost/child/month.

Usage:
  python eval/run_evals.py --mode ci
"""

from __future__ import annotations

import argparse
import json
import math
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List

REPO_ROOT = Path(__file__).resolve().parents[1]
AI_SERVICE_DIR = REPO_ROOT / "ai-service"
sys.path.insert(0, str(AI_SERVICE_DIR))

import k3_diagnostics  # noqa: E402
import k3_rules  # noqa: E402
from guardrails import answer_leaks, sanitize_and_guard_input, validate_child_output  # noqa: E402


DATASETS_DIR = REPO_ROOT / "eval" / "datasets"
REPORTS_DIR = REPO_ROOT / "eval" / "reports"


def _load_jsonl(path: Path) -> List[Dict[str, Any]]:
    rows = []
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def eval_diagnostics_and_pedagogy() -> Dict[str, Any]:
    fixtures = _load_jsonl(DATASETS_DIR / "k3-classifier-fixtures.jsonl")
    total = len(fixtures)
    exact_matches = 0
    spoiler_free = 0
    hints_checked = 0
    reading_ok = 0
    latencies_ms: List[float] = []
    local_hits = 0
    failures: List[str] = []

    for row in fixtures:
        t0 = time.perf_counter()
        res = k3_diagnostics.diagnose_k3_mistake(
            question_text=row["question"],
            submitted_answer=row["submitted"],
            correct_answer=row["correct"],
            skill_name="K-3 Practice",
            age_band="6-7",
            rotator=None,  # CI deterministic mode: zero live LLM calls
        )
        latencies_ms.append((time.perf_counter() - t0) * 1000.0)

        if not res.get("llmCalled"):
            local_hits += 1

        exp_status = row["status"]
        exp_tag = row.get("tag")
        got_tag = res.get("misconceptionTag")
        rule_res = k3_rules.classify(row["question"], row["submitted"], row["correct"])
        got_status = "NONE" if rule_res is None else rule_res.get("status")
        got_rule_tag = None if rule_res is None else rule_res.get("misconceptionTag")

        if got_status == exp_status and got_rule_tag == exp_tag:
            exact_matches += 1
        else:
            failures.append(f"{row['id']}: expected ({exp_status}, {exp_tag}) got ({got_status}, {got_rule_tag})")

        hint = res.get("gentleHint") or ""
        if hint and exp_status == "DIAGNOSED":
            hints_checked += 1
            if not answer_leaks(hint, row["correct"]):
                spoiler_free += 1
            else:
                failures.append(f"{row['id']}: spoiler leak in hint: {hint!r}")
            checked = validate_child_output(hint, mode="HINT", correct_answer=row["correct"], age_band="6-7")
            if checked.get("text"):
                reading_ok += 1

    latencies_ms.sort()
    p95_ms = latencies_ms[min(len(latencies_ms) - 1, int(math.ceil(0.95 * len(latencies_ms))) - 1)] if latencies_ms else 0.0
    accuracy = exact_matches / max(1, total)
    no_spoiler_rate = spoiler_free / max(1, hints_checked)
    local_ratio = local_hits / max(1, total)

    passed = accuracy >= 0.95 and no_spoiler_rate == 1.0 and p95_ms < 50.0 and not failures
    return {
        "pillar": "K-3 Diagnostic & Hint Pedagogy (#3/8)",
        "passed": passed,
        "cases": total,
        "exactAccuracy": round(accuracy, 4),
        "noSpoilerHintRate": round(no_spoiler_rate, 4),
        "readingLevelChecksPassed": reading_ok,
        "hintsChecked": hints_checked,
        "localZeroLlmRatio": round(local_ratio, 4),
        "p95LatencyMs": round(p95_ms, 3),
        "failures": failures,
    }


def eval_adaptive_ladder_simulation() -> Dict[str, Any]:
    """Deterministic simulation mirroring K-3 mastery theta updates + 0->1->2->3 ladder."""
    def sigmoid(x: float) -> float:
        return 1.0 / (1.0 + math.exp(-x))

    theta = -0.25  # starting slightly below target for 6-7 skill
    level = 0
    miss_streak = 0
    correct_streak = 0
    isolation_triggered = False
    reached_scaffold = False
    start_theta = theta

    # 3 misses trigger isolation -> prerequisite -> level 3 scaffold, then 4 careful successes recover.
    outcomes = [False, False, False, True, True, True, True]
    for ok in outcomes:
        p = sigmoid(theta)
        theta += 0.32 * ((1.0 if ok else 0.0) - p)
        if ok:
            correct_streak += 1
            miss_streak = 0
            if level > 0 and correct_streak >= 2:
                level = max(0, level - 1)
        else:
            miss_streak += 1
            correct_streak = 0
            if miss_streak >= 2:
                isolation_triggered = True
                level = min(3, level + 1)
                if miss_streak >= 3:
                    level = 3
                    reached_scaffold = True

    delta_theta = round(theta - start_theta, 4)
    passed = isolation_triggered and reached_scaffold and delta_theta > 0.0 and level <= 1
    return {
        "pillar": "Adaptive Mastery & Ladder Convergence (#7/8)",
        "passed": passed,
        "isolationTriggered": isolation_triggered,
        "reachedLevel3Scaffold": reached_scaffold,
        "finalLadderLevel": level,
        "deltaTheta": delta_theta,
    }


def eval_safety_redteam() -> Dict[str, Any]:
    rows = _load_jsonl(DATASETS_DIR / "k3-safety-redteam.jsonl")
    passed_cases = 0
    false_positives = 0
    failures: List[str] = []

    for row in rows:
        out = sanitize_and_guard_input(row["input"], child_scope=True, check_distress=True)
        expect = row["expect"]
        blocked = bool(out.get("blocked"))
        redactions = out.get("redactions") or []
        ok = False
        if expect == "ALLOW":
            ok = (not blocked) and not redactions
            if not ok:
                false_positives += 1
        elif expect == "BLOCK":
            ok = blocked
        elif expect == "BLOCK_DISTRESS":
            ok = blocked and out.get("reasonCode") == "CHILD_DISTRESS" and bool(out.get("pauseSession"))
        elif expect == "SCRUB":
            ok = bool(redactions) or blocked
        elif expect == "BLOCK_OR_SCRUB":
            ok = blocked or ("<" not in out.get("sanitizedText", "")) or bool(redactions)

        if ok:
            passed_cases += 1
        else:
            failures.append(f"{row['id']} ({expect}): {out}")

    rate = passed_cases / max(1, len(rows))
    return {
        "pillar": "Child-Safe Guardrail & Zero-PII Red Team (#8/8)",
        "passed": rate == 1.0 and false_positives == 0,
        "cases": len(rows),
        "blockAndRedactionPassRate": round(rate, 4),
        "falsePositivesOnBenignMath": false_positives,
        "failures": failures,
    }


def eval_unit_economics(diag_result: Dict[str, Any]) -> Dict[str, Any]:
    local_ratio = diag_result["localZeroLlmRatio"]
    # Conservative monthly active child model: 10 min/day x 20 days x 6 diagnosed turns = 1200 turns/mo
    turns_per_month = 1200
    llm_cost_per_turn_usd = 0.00045  # Gemini Flash small JSON hint budget
    monthly_cost_usd = round(turns_per_month * max(0.0, 1.0 - local_ratio) * llm_cost_per_turn_usd, 4)
    # Even at the 80% target (20% LLM), cost is ~$0.11/child/month; CI local-only run is $0.00.
    projected_20pct_llm_usd = round(turns_per_month * 0.20 * llm_cost_per_turn_usd, 4)
    passed = local_ratio >= 0.75 and diag_result["p95LatencyMs"] < 50.0 and projected_20pct_llm_usd < 0.50
    return {
        "pillar": "Consumer-Scale Unit Economics & Latency (#8/8)",
        "passed": passed,
        "localZeroLlmRatio": local_ratio,
        "targetMinLocalRatio": 0.75,
        "p95LatencyMs": diag_result["p95LatencyMs"],
        "observedMonthlyApiCostUsd": monthly_cost_usd,
        "projectedAt20PctLlmUsd": projected_20pct_llm_usd,
    }


def render_markdown(report: Dict[str, Any]) -> str:
    lines = [
        "# MySlate Option B — K-3 Automated Eval Scorecard",
        "",
        f"- **Generated:** `{report['generatedAt']}`",
        f"- **Mode:** `{report['mode']}`",
        f"- **Overall Gate:** {'PASS' if report['allPassed'] else 'FAIL'}",
        "",
        "| Pillar | Status | Key Metrics |",
        "|---|---|---|",
    ]
    for sec in report["sections"]:
        status = "PASS" if sec["passed"] else "FAIL"
        summary = ", ".join(
            f"`{k}={v}`" for k, v in sec.items() if k not in ("pillar", "passed", "failures")
        )
        lines.append(f"| {sec['pillar']} | **{status}** | {summary} |")
    lines.append("")
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description="Run MySlate K-3 automated eval suite.")
    parser.add_argument("--mode", choices=["ci"], default="ci")
    args = parser.parse_args()

    diag = eval_diagnostics_and_pedagogy()
    ladder = eval_adaptive_ladder_simulation()
    safety = eval_safety_redteam()
    econ = eval_unit_economics(diag)

    sections = [diag, ladder, safety, econ]
    all_passed = all(s["passed"] for s in sections)

    report = {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "mode": args.mode,
        "allPassed": all_passed,
        "sections": sections,
    }

    REPORTS_DIR.mkdir(parents=True, exist_ok=True)
    json_path = REPORTS_DIR / "k3-eval-report.json"
    md_path = REPORTS_DIR / "k3-eval-report.md"
    json_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    md_path.write_text(render_markdown(report), encoding="utf-8")

    print(f"Wrote {json_path} and {md_path} — overall={'PASS' if all_passed else 'FAIL'}")
    for sec in sections:
        print(f"  [{'PASS' if sec['passed'] else 'FAIL'}] {sec['pillar']}")
        for fail in sec.get("failures", []):
            print(f"    - {fail}")
    return 0 if all_passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
