"""
Gunicorn settings for the ai-service container.

`on_starting` runs once in the master before any worker boots, so a missing
AI_SERVICE_SECRET fails the deploy immediately instead of starting a service
that answers every request with 401.
"""

import os

bind = f"0.0.0.0:{os.environ.get('PORT', '8000')}"

# Two workers fit Render's free 512 MB instance with headroom; gthread lets a
# worker keep serving while another request waits on Gemini.
workers = int(os.environ.get("WEB_CONCURRENCY", "2"))
worker_class = "gthread"
threads = int(os.environ.get("GUNICORN_THREADS", "4"))

# Above the 3500 ms Gemini budget, below anything that would hang a worker indefinitely.
timeout = 30
graceful_timeout = 20
keepalive = 5

# Load the app once and share it, instead of once per worker: half the start-up work.
preload_app = True

accesslog = "-"
errorlog = "-"


def post_worker_init(worker):
    """The worker can answer now; fetch the slow Gemini SDK behind it, ready for the first mistake that needs it."""
    from gemini_rotator import GeminiKeyRotator, load_sdk_in_background

    if GeminiKeyRotator().is_configured():
        load_sdk_in_background()


def on_starting(server):
    import logging
    from guardrails import assert_secure_startup

    assert_secure_startup()
    if workers > 1 and not os.environ.get("REDIS_URL", "").strip():
        logging.getLogger("gunicorn.error").warning(
            "WEB_CONCURRENCY=%d without REDIS_URL: AI routing telemetry will be per-worker memory only (#44).",
            workers,
        )
