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


# Nothing here uses gunicorn's control interface, and its socket would need a home folder the user does not have.
control_socket_disable = True

# On a small share of one CPU, importing the Gemini SDK would slow the very answers that woke the service.
SDK_DELAY_SECONDS = 20


def sdk_delay(worker_age):
    """Seconds before this worker fetches the SDK. Workers take turns, so one is always free to answer."""
    return SDK_DELAY_SECONDS * (1 + (worker_age - 1) % max(1, workers))


def post_worker_init(worker):
    """Answer first, then fetch the slow Gemini SDK. A mistake that needs it sooner starts it at once."""
    from gemini_rotator import GeminiKeyRotator, load_sdk_later

    if GeminiKeyRotator().is_configured():
        load_sdk_later(sdk_delay(worker.age))


def on_starting(server):
    import logging
    from guardrails import assert_secure_startup

    assert_secure_startup()
    if workers > 1 and not os.environ.get("REDIS_URL", "").strip():
        logging.getLogger("gunicorn.error").warning(
            "WEB_CONCURRENCY=%d without REDIS_URL: AI routing telemetry will be per-worker memory only (#44).",
            workers,
        )
