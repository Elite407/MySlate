"""
Multi-account Gemini API key rotator with configurable GEMINI_MODELS fallback
and a strict wall-clock budget that fits inside Spring Boot's read timeout.

Budget contract: every attempt is given only the time remaining on the shared
deadline, so the whole call (all keys, all models, all retries) finishes within
`timeout_ms` plus a small scheduling margin. The Java callers allow 1000 ms connect
+ 4000 ms read, so the default budget here is 3500 ms.

Importing google-genai is most of this service's start-up work, and most answers never need it. So the
service starts without it: `load_sdk_later` fetches it once the first answers are out, or a request that needs it does.
"""

import itertools
import os
import threading
import time
from typing import Dict, List, Optional

from k3_rules import MODEL_TAGS


DEFAULT_GEMINI_MODELS = [
    "gemini-2.5-flash",
    "gemini-2.5-flash-lite",
    "gemini-2.0-flash",
]

DEFAULT_BUDGET_MS = 3500

# Low, so the same mistake gets much the same hint.
TEMPERATURE = 0.2
# Far above a hint's size. It also covers the model's own thinking, which counts towards it.
MAX_OUTPUT_TOKENS = 2048
# What every answer must look like. The service makes one kind of request: diagnose a mistake.
DIAGNOSIS_SCHEMA = {
    "type": "OBJECT",
    "properties": {
        "misconceptionTag": {"type": "STRING", "enum": MODEL_TAGS},
        "whyItHappened": {"type": "STRING"},
        "isolatedMicroSkill": {"type": "STRING"},
        "gentleHint": {"type": "STRING"},
    },
    "required": ["misconceptionTag", "whyItHappened", "isolatedMicroSkill", "gentleHint"],
}

# An attempt with less than this left cannot realistically complete a Gemini round trip,
# so it is skipped rather than started (starting it would overrun the deadline).
MIN_ATTEMPT_MS = 800


_sdk_loading: Optional[threading.Thread] = None
_sdk_lock = threading.Lock()


def _load_sdk() -> None:
    from google import genai  # noqa: F401
    from google.genai import errors, types  # noqa: F401


def load_sdk_in_background() -> threading.Thread:
    """Starts the import once per process, however many callers ask."""
    global _sdk_loading
    with _sdk_lock:
        if _sdk_loading is None:
            _sdk_loading = threading.Thread(target=_load_sdk, name="load-gemini-sdk", daemon=True)
            _sdk_loading.start()
        return _sdk_loading


def load_sdk_later(seconds: float) -> threading.Timer:
    """The same import after a wait. If a request needs the SDK first, that starts it and this does nothing more."""
    timer = threading.Timer(seconds, load_sdk_in_background)
    timer.daemon = True
    timer.start()
    return timer


def resolve_configured_models(explicit_models: Optional[List[str]] = None) -> List[str]:
    if explicit_models:
        cleaned = [m.strip() for m in explicit_models if m and m.strip()]
        if cleaned:
            return cleaned
    env_models = os.environ.get("GEMINI_MODELS", "")
    if env_models.strip():
        parsed = [m.strip() for m in env_models.split(",") if m.strip()]
        if parsed:
            return parsed
    return list(DEFAULT_GEMINI_MODELS)


class GeminiKeyRotator:
    FALLBACK_MODELS = DEFAULT_GEMINI_MODELS

    RETRYABLE_CODES = (
        "429", "RESOURCE_EXHAUSTED",
        "500", "502", "503", "504",
        "UNAVAILABLE", "DEADLINE_EXCEEDED", "INTERNAL",
    )

    def __init__(
        self,
        api_keys: Optional[List[str]] = None,
        timeout_ms: int = DEFAULT_BUDGET_MS,
        retry_delay_s: float = 0.15,
    ):
        if api_keys is None:
            raw_keys = os.environ.get("GEMINI_API_KEYS", "") or os.environ.get("GEMINI_API_KEY", "")
            api_keys = raw_keys.split(",")

        self.api_keys = [k.strip() for k in api_keys if k and k.strip()]
        self.key_cycle = itertools.cycle(self.api_keys) if self.api_keys else None
        self.timeout_ms = max(500, int(timeout_ms))
        self.retry_delay_s = max(0.0, float(retry_delay_s))
        # One client per key, built lazily and reused across attempts and calls.
        self._clients: Dict[str, "genai.Client"] = {}

    def is_configured(self) -> bool:
        return bool(self.api_keys) and "AI_MOCK_ONLY" not in os.environ

    def _client_for(self, key: str) -> "genai.Client":
        client = self._clients.get(key)
        if client is None:
            from google import genai
            client = genai.Client(api_key=key)
            self._clients[key] = client
        return client

    @staticmethod
    def _request_config(remaining_ms: int):
        from google.genai import types
        return types.GenerateContentConfig(
            temperature=TEMPERATURE,
            max_output_tokens=MAX_OUTPUT_TOKENS,
            response_mime_type="application/json",
            response_schema=DIAGNOSIS_SCHEMA,
            http_options=types.HttpOptions(
                timeout=remaining_ms,
                retry_options=types.HttpRetryOptions(attempts=1),
            )
        )

    def _sleep_within(self, deadline: float) -> None:
        sleep_for = min(self.retry_delay_s, max(0.0, deadline - time.monotonic()))
        if sleep_for > 0:
            time.sleep(sleep_for)

    def generate_content(self, prompt: str, models: Optional[List[str]] = None) -> str:
        text, _usage = self.generate_content_with_usage(prompt, models=models)
        return text

    def generate_content_with_usage(self, prompt: str, models: Optional[List[str]] = None):
        """Returns (text, usage_dict) where usage_dict has promptTokens, completionTokens, and model."""
        if not self.api_keys:
            raise ValueError("No Gemini API keys configured in GEMINI_API_KEYS or GEMINI_API_KEY.")

        model_list = resolve_configured_models(models)
        deadline = time.monotonic() + (self.timeout_ms / 1000.0)
        # Just after a start the SDK may still be loading. Waiting for it counts against the same deadline.
        loading = load_sdk_in_background()
        loading.join(timeout=self.timeout_ms / 1000.0)
        if loading.is_alive():
            raise TimeoutError(f"The Gemini SDK was still loading after {self.timeout_ms}ms")
        from google.genai.errors import APIError
        dead_keys: set = set()
        last_error: Optional[BaseException] = None

        for model_name in model_list:
            for _ in range(len(self.api_keys)):
                if len(dead_keys) == len(self.api_keys):
                    raise RuntimeError(f"Every Gemini key was rejected. Last error: {last_error}")

                remaining_ms = int((deadline - time.monotonic()) * 1000)
                if remaining_ms < MIN_ATTEMPT_MS:
                    raise TimeoutError(
                        f"Gemini budget ({self.timeout_ms}ms) exhausted. Last error: {last_error}"
                    )

                key = next(self.key_cycle)
                if key in dead_keys:
                    continue

                try:
                    response = self._client_for(key).models.generate_content(
                        model=model_name,
                        contents=prompt,
                        config=self._request_config(remaining_ms),
                    )
                    if response and response.text:
                        meta = getattr(response, "usage_metadata", None)
                        prompt_tokens = int(getattr(meta, "prompt_token_count", 0) or 0) if meta is not None else 0
                        completion_tokens = (
                            int(getattr(meta, "candidates_token_count", 0) or 0) if meta is not None else 0
                        )
                        return response.text, {
                            "promptTokens": max(0, prompt_tokens),
                            "completionTokens": max(0, completion_tokens),
                            "model": model_name,
                        }
                except APIError as e:
                    last_error = e
                    err_msg = str(e)
                    if "404" in err_msg or "NOT_FOUND" in err_msg:
                        break  # model unavailable: move on to the next fallback model
                    if any(code in err_msg for code in self.RETRYABLE_CODES):
                        self._sleep_within(deadline)
                        continue
                    # Non-retryable for this key (e.g. 400/401/403 invalid or revoked key):
                    # stop using it for this request, but keep rotating through the others.
                    dead_keys.add(key)
                    continue
                except Exception as e:
                    last_error = e
                    self._sleep_within(deadline)
                    continue

        raise RuntimeError(f"All Gemini keys and fallback models failed. Last error: {last_error}")
