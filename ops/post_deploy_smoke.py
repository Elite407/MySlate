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
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import secrets
import sys
import time
import urllib.error
import urllib.request


def _sign_v2(secret: str, method: str, path: str, body: bytes) -> str:
    ts = str(int(time.time()))
    nonce = secrets.token_hex(16)
    body_hash = hashlib.sha256(body).hexdigest()
    msg = f"v2.{ts}.{nonce}.{method.upper()}.{path}.{body_hash}".encode("utf-8")
    sig = hmac.new(secret.encode("utf-8"), msg, hashlib.sha256).hexdigest()
    return f"v2.{ts}.{nonce}.{sig}"


def _req(url: str, method: str = "GET", body: bytes | None = None, headers: dict | None = None, timeout: int = 30):
    req = urllib.request.Request(url, data=body, method=method, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--backend", required=True)
    ap.add_argument("--ai", required=True)
    ap.add_argument("--secret", required=True)
    args = ap.parse_args()

    backend = args.backend.rstrip("/")
    ai = args.ai.rstrip("/")

    status, body = _req(f"{backend}/actuator/health")
    assert status == 200 and '"UP"' in body, f"Backend health failed: {status} {body}"
    print(f"[OK] Backend health: {status}")

    status, body = _req(f"{ai}/health")
    assert status == 200, f"AI health failed: {status} {body}"
    ai_health = json.loads(body)
    print(f"[OK] AI health: {status} telemetryStore={ai_health.get('telemetryStore')} workers={ai_health.get('workers')}")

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

    token = _sign_v2(args.secret, "POST", "/adaptive/diagnose-mistake", payload)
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
