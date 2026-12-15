"""
Multi-account Gemini API key rotator with configurable GEMINI_MODELS fallback
and strict wall-clock retry budget matching Spring Boot's <=5s timeout.
"""

import itertools
import os
import time
from typing import List, Optional
from google import genai
from google.genai import types
from google.genai.errors import APIError


DEFAULT_GEMINI_MODELS = [
    "gemini-2.5-flash",
    "gemini-2.5-flash-lite",
    "gemini-2.0-flash",
]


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
        timeout_ms: int = 4500,
        retry_delay_s: float = 0.15,
    ):
        if api_keys is None:
            raw_keys = os.environ.get("GEMINI_API_KEYS", "") or os.environ.get("GEMINI_API_KEY", "")
            api_keys = raw_keys.split(",")

        self.api_keys = [k.strip() for k in api_keys if k and k.strip()]
        self.key_cycle = itertools.cycle(self.api_keys) if self.api_keys else None
        self.timeout_ms = max(500, int(timeout_ms))
        self.retry_delay_s = max(0.0, float(retry_delay_s))
        self.http_options = types.HttpOptions(
            timeout=self.timeout_ms,
            retry_options=types.HttpRetryOptions(attempts=1),
        )

    def is_configured(self) -> bool:
        return bool(self.api_keys) and "AI_MOCK_ONLY" not in os.environ

    def generate_content(self, prompt: str, models: Optional[List[str]] = None) -> str:
        if not self.api_keys:
            raise ValueError("No Gemini API keys configured in GEMINI_API_KEYS or GEMINI_API_KEY.")

        model_list = resolve_configured_models(models)
        deadline = time.monotonic() + (self.timeout_ms / 1000.0)
        last_error = None

        for model_name in model_list:
            for _ in range(len(self.api_keys)):
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise TimeoutError(f"Gemini retry budget ({self.timeout_ms}ms) exhausted. Last error: {last_error}")

                key = next(self.key_cycle)
                try:
                    client = genai.Client(api_key=key, http_options=self.http_options)
                    response = client.models.generate_content(
                        model=model_name,
                        contents=prompt,
                    )
                    if response and response.text:
                        return response.text
                except APIError as e:
                    last_error = e
                    err_msg = str(e)
                    if "404" in err_msg or "NOT_FOUND" in err_msg:
                        break
                    if any(code in err_msg for code in self.RETRYABLE_CODES):
                        sleep_for = min(self.retry_delay_s, max(0.0, deadline - time.monotonic()))
                        if sleep_for > 0:
                            time.sleep(sleep_for)
                        continue
                    raise e
                except Exception as e:
                    last_error = e
                    sleep_for = min(self.retry_delay_s, max(0.0, deadline - time.monotonic()))
                    if sleep_for > 0:
                        time.sleep(sleep_for)
                    continue

        raise RuntimeError(f"All Gemini keys and fallback models failed. Last error: {last_error}")
