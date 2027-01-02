#!/usr/bin/env python3
"""
Post-deploy smoke verification for MySlate Option B (#44).

Checks:
  1. Backend GET /actuator/health -> 200 UP.
  2. AI Service GET /health -> 200 UP and reports telemetryStore (redis vs memory).
  3. AI Service POST /adaptive/diagnose-mistake without token -> 401.
  4. Signed v2 HMAC POST /adaptive/diagnose-mistake -> 200 handled by AI service (not fallback).

Usage:
  python ops/post_deploy_smoke.py --backend https://... --ai https://... --secret <AI_SERVICE_SECRET>

Without --secret (or the AI_SERVICE_SECRET variable) check 4 is skipped, and the script says so.
With --backend-commit or --ai-commit it first waits until that service runs that commit.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

# The service's own signing code: a copy here once drifted, and every signed check failed.
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "ai-service"))
from guardrails import compute_service_token  # noqa: E402


def _req(url: str, method: str = "GET", body: bytes | None = None, headers: dict | None = None, timeout: int = 30):
    req = urllib.request.Request(url, data=body, method=method, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8", "replace")
    except (urllib.error.URLError, TimeoutError) as err:
        return 0, str(err)


def _commit_of(body: str) -> str:
    try:
        return str(json.loads(body).get("commit") or "")
    except (ValueError, AttributeError):
        return ""


def _wait_for(url: str, commit: str = "", minutes: float = 20, pause: float = 15) -> str:
    """Waits until the page answers 200 and, if a commit is given, names it. A sleeping service needs minutes."""
    deadline = time.monotonic() + minutes * 60
    while True:
        status, body = _req(url, timeout=130)
        if status == 200 and _commit_of(body).startswith(commit):
            return body
        if time.monotonic() >= deadline:
            raise AssertionError(f"{url} did not answer as expected in {minutes} minutes: {status} {body[:200]}")
        time.sleep(pause)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--backend", required=True)
    ap.add_argument("--ai", required=True)
    ap.add_argument("--secret", default=os.environ.get("AI_SERVICE_SECRET", ""))
    ap.add_argument("--backend-commit", default="", help="wait until the backend runs this commit")
    ap.add_argument("--ai-commit", default="", help="wait until the AI service runs this commit")
    args = ap.parse_args()

    backend = args.backend.rstrip("/")
    ai = args.ai.rstrip("/")

    if args.backend_commit:
        _wait_for(f"{backend}/actuator/info", args.backend_commit)
        print(f"[OK] Backend runs {args.backend_commit[:7]}")
    _wait_for(f"{backend}/actuator/health")
    _wait_for(f"{ai}/health", args.ai_commit)
    if args.ai_commit:
        print(f"[OK] AI service runs {args.ai_commit[:7]}")

    status, body = _req(f"{backend}/actuator/health")
    assert status == 200 and '"UP"' in body, f"Backend health failed: {status} {body}"
    print(f"[OK] Backend health: {status}")

    status, body = _req(f"{ai}/health")
    assert status == 200, f"AI health failed: {status} {body}"
    ai_health = json.loads(body)
    print(f"[OK] AI health: {status} telemetryStore={ai_health.get('telemetryStore')}")

    payload = json.dumps({
        "questionText": "What is 42 - 17?",
        "submittedAnswer": "35",
        "correctAnswer": "25",
        "skillName": "Two-Digit Subtraction",
        "ageBand": "6-7",
    }).encode("utf-8")

    unauth_status, _ = _req(
        f"{ai}/adaptive/diagnose-mistake",
        method="POST",
        body=payload,
        headers={"Content-Type": "application/json"},
    )
    assert unauth_status == 401, f"Expected 401 without token, got {unauth_status}"
    print("[OK] AI auth fails closed (401 without token)")

    if not args.secret:
        print("[SKIPPED] Signed diagnosis: no AI_SERVICE_SECRET was given")
        return 0

    token = compute_service_token(args.secret, "POST", "/adaptive/diagnose-mistake", payload)
    diag_status, diag_body = _req(
        f"{ai}/adaptive/diagnose-mistake",
        method="POST",
        body=payload,
        headers={"Content-Type": "application/json", "X-AI-Service-Token": token},
    )
    assert diag_status == 200, f"Signed diagnosis failed: {diag_status} {diag_body}"
    diag = json.loads(diag_body)
    print(f"[OK] Signed diagnosis: tier={diag.get('tier')} tag={diag.get('misconceptionTag')}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
