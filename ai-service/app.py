"""
Flask Microservice for MySlate K-3 Private AI Tutor & Adaptive Diagnostic Engine.
Provides authenticated REST endpoints for Spring Boot backend integration.
"""

import logging
import os
from dotenv import load_dotenv
load_dotenv()

from flask import Flask, request, jsonify
from werkzeug.exceptions import HTTPException
from adaptive_ai import diagnose_adaptive_mistake, generate_child_tutor_hint
from guardrails import assert_secure_startup, normalize_age_band, verify_service_token
from k3_diagnostics import ROUTING_TELEMETRY

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

app = Flask(__name__)
# Reject anything bigger with 413 before it is buffered into memory.
app.config["MAX_CONTENT_LENGTH"] = int(os.environ.get("AI_SERVICE_MAX_BODY_BYTES", 10 * 1024 * 1024))


@app.before_request
def authenticate_internal_service():
    if request.path == "/health":
        return None
    token = request.headers.get("X-AI-Service-Token")
    # The v2 token is bound to the exact body bytes. get_data(cache=True) keeps them for JSON and
    # form parsing afterwards, and still honours MAX_CONTENT_LENGTH (413).
    body = request.get_data(cache=True)
    ok, reason = verify_service_token(token, request.method, request.path, body=body, remote_addr=request.remote_addr)
    if not ok:
        return jsonify({"error": "Unauthorized AI service request", "reasonCode": reason}), 401
    return None


@app.errorhandler(Exception)
def handle_unexpected_error(err):
    if isinstance(err, HTTPException):
        # Keep 404/405/413 etc. as themselves so misrouting stays visible to callers.
        return jsonify({"error": err.name, "status": err.code}), err.code
    logger.exception("Unhandled error in ai-service: %s", err)
    return jsonify({"error": "Internal AI service error"}), 500


@app.route("/health", methods=["GET"])
def health_check():
    # Public, so no counters here: those are on /metrics/routing, which needs a token.
    return jsonify({
        "status": "UP",
        "service": "myslate-k3-ai",
        "engine": "python-flask",
        "version": "3.0.0",
        # Render sets this. It tells "merged" apart from "live".
        "commit": os.environ.get("RENDER_GIT_COMMIT", "unknown"),
        "telemetryStore": ROUTING_TELEMETRY.snapshot().get("backend", "memory"),
    }), 200


@app.route("/metrics/routing", methods=["GET"])
def routing_metrics():
    routing = ROUTING_TELEMETRY.snapshot()
    routing["telemetryStore"] = routing.get("backend", "memory")
    routing["workers"] = int(os.environ.get("WEB_CONCURRENCY", "1"))
    return jsonify(routing), 200


@app.route("/adaptive/diagnose-mistake", methods=["POST"])
def adaptive_diagnose_mistake():
    data = request.get_json(force=True, silent=True) or {}
    question_text = (data.get("questionText") or "").strip()
    if not question_text:
        return jsonify({"error": "Missing required field: questionText"}), 400

    res = diagnose_adaptive_mistake(
        question_text=question_text,
        submitted_answer=str(data.get("submittedAnswer") or ""),
        correct_answer=str(data.get("correctAnswer") or ""),
        skill_name=str(data.get("skillName") or data.get("subtopicName") or ""),
        age_band=normalize_age_band(data.get("ageBand")),
        known_names=data.get("knownNames") if isinstance(data.get("knownNames"), list) else None,
    )
    if res.get("status") == "GUARDRAIL_BLOCKED":
        return jsonify(res), 422
    return jsonify(res), 200


@app.route("/tutor/hint", methods=["POST"])
def tutor_hint():
    data = request.get_json(force=True, silent=True) or {}
    question_text = (data.get("questionText") or "").strip()
    if not question_text:
        return jsonify({"error": "Missing required field: questionText"}), 400

    res = generate_child_tutor_hint(
        question_text=question_text,
        submitted_answer=str(data.get("submittedAnswer") or ""),
        correct_answer=str(data.get("correctAnswer") or ""),
        skill_name=str(data.get("skillName") or data.get("subtopicName") or ""),
        age_band=normalize_age_band(data.get("ageBand")),
        known_names=data.get("knownNames") if isinstance(data.get("knownNames"), list) else None,
    )
    if res.get("status") == "GUARDRAIL_BLOCKED":
        return jsonify(res), 422
    return jsonify(res), 200


if __name__ == "__main__":
    assert_secure_startup()
    port = int(os.environ.get("PORT", 8000))
    app.run(host="0.0.0.0", port=port)
