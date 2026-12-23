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
from context_pyramid import ContextPyramid
from synthesizer import LectureSynthesizer
from rag_service import extract_text_from_pdf, answer_with_rag
from embeddings_rag import semantic_search_chunks
from transcript_loader import fetch_youtube_transcript, group_transcript_chunks
from adaptive_ai import (
    auto_tag_question,
    explain_adaptive_mistake,
    diagnose_adaptive_mistake,
    generate_child_tutor_hint,
    generate_adaptive_question,
    compute_tag_cooccurrence,
)
from instructor_ai import (
    suggest_quiz_questions,
    summarize_performance_trends,
)
from guardrails import assert_secure_startup, normalize_age_band, verify_service_token, sanitize_and_guard_input
from k3_diagnostics import ROUTING_TELEMETRY

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

app = Flask(__name__)
# Largest legitimate body is a lecture PDF on /assistant/ask-with-pdf; reject anything bigger with 413
# before it is buffered into memory.
app.config["MAX_CONTENT_LENGTH"] = int(os.environ.get("AI_SERVICE_MAX_BODY_BYTES", 10 * 1024 * 1024))
synthesizer = LectureSynthesizer()

MAX_TOP_K = 50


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
    routing = ROUTING_TELEMETRY.snapshot()
    return jsonify({
        "status": "UP",
        "service": "socrates-os-ai-synthesizer",
        "engine": "python-flask",
        "version": "2.0.0-option-b",
        "telemetryStore": routing.get("backend", "memory"),
        "workers": int(os.environ.get("WEB_CONCURRENCY", "1")),
        "routing": routing,
    }), 200


@app.route("/metrics/routing", methods=["GET"])
def routing_metrics():
    routing = ROUTING_TELEMETRY.snapshot()
    routing["telemetryStore"] = routing.get("backend", "memory")
    routing["workers"] = int(os.environ.get("WEB_CONCURRENCY", "1"))
    return jsonify(routing), 200


@app.route("/synthesize", methods=["POST"])
def run_synthesis():
    data = request.get_json(force=True, silent=True)
    if not data:
        return jsonify({"error": "Missing JSON request body"}), 400

    try:
        pyramid = ContextPyramid(**data)
        result = synthesizer.synthesize(pyramid)
        return jsonify(result.model_dump()), 200
    except ValueError as e:
        return jsonify({"error": str(e)}), 400
    except Exception:
        logger.exception("Synthesis failed")
        return jsonify({"error": "Synthesis failed due to an internal error"}), 500


@app.route("/assistant", methods=["POST"])
def run_assistant():
    data = request.get_json(force=True, silent=True)
    if not data:
        return jsonify({"error": "Missing JSON request body"}), 400

    prompt = data.get("prompt", "")
    course_title = data.get("courseTitle", "")
    context_title = data.get("contextTitle", "")
    context_snippet = data.get("contextSnippet", "")

    guard = sanitize_and_guard_input(prompt, child_scope=False)
    if guard["blocked"]:
        return jsonify({
            "status": "GUARDRAIL_BLOCKED",
            "reasonCode": guard["reasonCode"],
            "response": guard["safeMessage"],
            "followUps": [],
        }), 422

    reply = synthesizer.generate_assistant_reply(prompt, course_title, context_title, context_snippet)
    follow_ups = synthesizer.generate_follow_ups(prompt, context_title, context_snippet)
    return jsonify({
        "response": reply,
        "followUps": follow_ups
    }), 200


@app.route("/assistant/ask-with-pdf", methods=["POST"])
def ask_with_pdf():
    json_body = request.get_json(silent=True) or {}
    question = (request.form.get("question") or json_body.get("question") or "").strip()

    if not question:
        return jsonify({"error": "Missing required field: question"}), 400

    pdf_text = ""
    uploaded_file = request.files.get("file")
    if uploaded_file and uploaded_file.filename:
        try:
            pdf_text = extract_text_from_pdf(uploaded_file.read())
        except ValueError as e:
            return jsonify({"error": str(e)}), 400

    video_id = request.form.get("videoId") or json_body.get("videoId")
    lecture_title = request.form.get("lectureTitle") or json_body.get("lectureTitle") or "Course Lecture"
    course_title = request.form.get("courseTitle") or json_body.get("courseTitle") or "Course Content"
    transcript_text = request.form.get("transcriptText") or json_body.get("transcriptText")

    result = answer_with_rag(
        question=question,
        pdf_text=pdf_text,
        video_id=video_id,
        lecture_title=lecture_title,
        transcript_text=transcript_text,
        course_title=course_title,
    )
    if result.get("mode") == "GUARDRAIL_BLOCKED":
        return jsonify(result), 422
    return jsonify(result), 200


@app.route("/search/semantic", methods=["POST"])
def semantic_lecture_search():
    data = request.get_json(force=True, silent=True) or {}
    query = (data.get("query") or "").strip()
    if not query:
        return jsonify({"error": "Missing required field: query"}), 400

    raw_top_k = data.get("topK", 5)
    try:
        top_k = int(5 if raw_top_k is None else raw_top_k)
    except (TypeError, ValueError):
        return jsonify({"error": "topK must be an integer between 1 and 50"}), 400

    if top_k < 1 or top_k > MAX_TOP_K:
        return jsonify({"error": f"topK must be between 1 and {MAX_TOP_K}"}), 400

    chunks = data.get("chunks") or []
    video_id = data.get("videoId")
    lecture_title = data.get("lectureTitle") or "Course Lecture"
    if not chunks and video_id:
        chunks = group_transcript_chunks(fetch_youtube_transcript(video_id, lecture_title), window_size=8)

    results = semantic_search_chunks(query, chunks, top_k=top_k)
    return jsonify({"query": query, "results": results}), 200


@app.route("/adaptive/auto-tag", methods=["POST"])
def adaptive_auto_tag():
    data = request.get_json(force=True, silent=True) or {}
    question_text = (data.get("questionText") or "").strip()
    available = data.get("availableSubtopics") or []
    if not question_text:
        return jsonify({"error": "Missing required field: questionText"}), 400
    guard = sanitize_and_guard_input(question_text, child_scope=False, check_distress=False)
    if guard["blocked"]:
        return jsonify({"status": "GUARDRAIL_BLOCKED", "reasonCode": guard["reasonCode"], "suggestions": []}), 422
    suggestions = auto_tag_question(question_text, available)
    return jsonify({"suggestions": suggestions}), 200


@app.route("/adaptive/explain-mistake", methods=["POST"])
def adaptive_explain_mistake():
    data = request.get_json(force=True, silent=True) or {}
    question_text = (data.get("questionText") or "").strip()
    if not question_text:
        return jsonify({"error": "Missing required field: questionText"}), 400
    res = explain_adaptive_mistake(
        question_text=question_text,
        submitted_answer=data.get("submittedAnswer") or "",
        correct_answer=data.get("correctAnswer") or "",
        video_id=data.get("videoId"),
        lecture_title=data.get("lectureTitle") or "Course Lecture",
        transcript_text=data.get("transcriptText"),
    )
    if res.get("mode") == "GUARDRAIL_BLOCKED":
        return jsonify(res), 422
    return jsonify(res), 200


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


@app.route("/adaptive/generate-question", methods=["POST"])
def adaptive_generate_question():
    data = request.get_json(force=True, silent=True) or {}
    target_subtopics = [str(t) for t in (data.get("targetSubtopics") or []) if t is not None]
    course_title = data.get("courseTitle") or "Course"
    difficulty = data.get("difficulty") or "MEDIUM"
    for field in [course_title, *target_subtopics]:
        guard = sanitize_and_guard_input(str(field), child_scope=False, check_distress=False)
        if guard["blocked"]:
            return jsonify({"status": "GUARDRAIL_BLOCKED", "reasonCode": guard["reasonCode"]}), 422
    generated = generate_adaptive_question(target_subtopics, course_title, difficulty)
    return jsonify(generated), 200


@app.route("/adaptive/cooccurrence", methods=["POST"])
def adaptive_cooccurrence():
    data = request.get_json(force=True, silent=True) or {}
    tag_sets = data.get("tagSets") or []
    pairs = compute_tag_cooccurrence(tag_sets)
    return jsonify({"pairs": pairs}), 200


@app.route("/instructor/suggest-questions", methods=["POST"])
def instructor_suggest_questions():
    data = request.get_json(force=True, silent=True) or {}
    lesson_title = (data.get("lessonTitle") or data.get("lesson_title") or "Course Lesson").strip()
    transcript_text = data.get("transcriptText") or data.get("transcript_text")
    video_id = data.get("videoId") or data.get("video_id")
    count = data.get("count", 5)
    question_types = data.get("questionTypes") or data.get("question_types") or ["MULTIPLE_CHOICE"]
    difficulty = data.get("difficulty") or "MEDIUM"

    try:
        result = suggest_quiz_questions(
            transcript_text=transcript_text,
            video_id=video_id,
            lesson_title=lesson_title,
            count=count,
            question_types=question_types,
            difficulty=difficulty,
        )
        return jsonify(result), 200
    except ValueError as e:
        return jsonify({"error": str(e)}), 400
    except Exception:
        logger.exception("Question suggestion failed")
        return jsonify({"error": "Question suggestion failed due to an internal error"}), 500


@app.route("/instructor/performance-summary", methods=["POST"])
def instructor_performance_summary():
    data = request.get_json(force=True, silent=True) or {}
    course_title = (data.get("courseTitle") or data.get("course_title") or "Course").strip()
    aggregated_metrics = data.get("aggregatedMetrics") or data.get("aggregated_metrics")
    if not isinstance(aggregated_metrics, dict):
        return jsonify({"error": "Missing required object: aggregatedMetrics"}), 400

    try:
        result = summarize_performance_trends(
            course_title=course_title,
            aggregated_metrics=aggregated_metrics,
        )
        return jsonify(result), 200
    except ValueError as e:
        return jsonify({"error": str(e)}), 400
    except Exception:
        logger.exception("Performance summary failed")
        return jsonify({"error": "Performance summary failed due to an internal error"}), 500


if __name__ == "__main__":
    assert_secure_startup()
    port = int(os.environ.get("PORT", 8000))
    app.run(host="0.0.0.0", port=port)
