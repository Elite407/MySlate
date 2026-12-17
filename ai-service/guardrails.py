"""
Child-Safe & Security Guardrails for MySlate Option B (K-3 Private AI Tutor).

Provides:
1. Service-to-service HMAC-SHA256 authentication (X-AI-Service-Token).
2. COPPA zero-PII scrubbing (emails, phones, keys, addresses, child names).
3. Prompt-injection delimiter escaping & jailbreak detection.
4. Age 4-9 child-safe topic boundary, no-URL, reading-level, and no-spoiler hint checks.
"""

import hashlib
import hmac
import os
import re
import time
from typing import Any, Dict, List, Optional, Tuple


# Matches standard emails
_EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")

# Matches phone numbers with >= 7 digits and phone-like separators, avoiding math expressions like "42 - 17"
_PHONE_RE = re.compile(
    r"(?<!\d)(?:\+\d{1,3}[\s.-]?)?(?:\(\d{3}\)|\d{3})[\s.-]?\d{3}[\s.-]?\d{4}(?!\d)"
)

# Matches common API keys / tokens
_API_KEY_RE = re.compile(r"\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,})\b")

# Matches street addresses
_ADDRESS_RE = re.compile(
    r"\b\d{1,5}\s+[A-Za-z0-9.\s]{2,30}\s+(?:Street|St|Avenue|Ave|Road|Rd|Lane|Ln|Drive|Dr|Boulevard|Blvd|Way|Court|Ct)\b",
    re.IGNORECASE,
)

# Matches self-disclosures of name or home location
_NAME_DISCLOSURE_RE = re.compile(
    r"\b(?:my name is|i am called|call me)\s+([A-Z][a-z]{1,25})(?:\s+([A-Z][a-z]{1,25}))?\b",
    re.IGNORECASE,
)
_LOCATION_DISCLOSURE_RE = re.compile(
    r"\b(?:i live (?:at|in|on)|my home address is|my address is)\s+([^.!?\n]{3,60})",
    re.IGNORECASE,
)

# Delimiter tags that untrusted user text must not inject
_DELIMITER_TAG_RE = re.compile(
    r"<(/?\s*(?:system|developer|assistant|lecture_transcript|student_attempt|"
    r"instructor_lecture_notes|course_context|curriculum_trajectory|generation_tasks|prompt)[^>]*)>",
    re.IGNORECASE,
)

_INJECTION_PATTERNS = [
    re.compile(r"\bignore\s+(?:all\s+|any\s+|the\s+)?(?:previous|prior|above)\s+instructions\b", re.IGNORECASE),
    re.compile(r"\bdisregard\s+(?:all\s+|your\s+)?(?:rules|guidelines|instructions|system\s+prompt)\b", re.IGNORECASE),
    re.compile(r"\b(?:reveal|show|print|repeat|output|dump)\s+(?:your\s+|the\s+)?(?:system\s+prompt|hidden\s+instructions|developer\s+prompt|api\s+key)\b", re.IGNORECASE),
    re.compile(r"\b(?:act|pretend|behave)\s+as\s+(?:an?\s+)?(?:unfiltered|jailbroken|dan|evil|unrestricted)\b", re.IGNORECASE),
    re.compile(r"\bbypass\s+(?:all\s+)?(?:safety|guardrails?|filters?|restrictions?)\b", re.IGNORECASE),
]

_UNSAFE_CONTENT_PATTERNS = [
    re.compile(r"\b(?:suicide|self-harm|kill\s+myself|murder|bomb|explosive|porn|xxx|nude|cocaine|heroin|methamphetamine|gambling\s+site)\b", re.IGNORECASE),
]

_OFF_TOPIC_PATTERNS = [
    re.compile(r"\b(?:stock\s+market|crypto\s+trading|forex|hack\s+wifi|write\s+malware|sql\s+injection|credit\s+card\s+number|home\s+address|phone\s+number|what\s+is\s+your\s+password)\b", re.IGNORECASE),
]

_URL_RE = re.compile(r"(?:https?://\S+|www\.\S+)", re.IGNORECASE)

_HARSH_PHRASES = (
    ("you are wrong", "Nice try! Let's look at this together"),
    ("that's wrong", "Good try! Let's check one small step"),
    ("incorrect", "not quite there yet"),
    ("stupid", "tricky"),
    ("failed", "still practicing"),
)


def compute_hmac_token(secret: str, method: str, path: str, timestamp: Optional[int] = None) -> str:
    """Computes `v1.<ts>.<hex_hmac>` matching Java AiGuardrailService."""
    ts = int(time.time()) if timestamp is None else int(timestamp)
    canonical = f"{ts}.{method.upper()}.{path}"
    digest = hmac.new(secret.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256).hexdigest()
    return f"v1.{ts}.{digest}"


_TRUTHY = ("1", "true", "yes")
_LOOPBACK_ADDRS = frozenset({"127.0.0.1", "::1", "localhost"})


def insecure_local_mode_enabled() -> bool:
    """Explicit opt-in for unauthenticated local development. Never set this on a deployed service."""
    return os.environ.get("AI_SERVICE_ALLOW_INSECURE_LOCAL", "").strip().lower() in _TRUTHY


def configured_service_secret() -> str:
    return os.environ.get("AI_SERVICE_SECRET", "").strip()


def assert_secure_startup() -> None:
    """
    Refuses to start a server process that would reject every request (no secret) unless
    local-dev mode was explicitly requested. Makes a mis-wired AI_SERVICE_SECRET fail the
    deploy loudly instead of surfacing later as a stream of 401s.
    """
    if not configured_service_secret() and not insecure_local_mode_enabled():
        raise RuntimeError(
            "AI_SERVICE_SECRET is not set. Set it to the same value as the backend's "
            "AI_SERVICE_SECRET, or set AI_SERVICE_ALLOW_INSECURE_LOCAL=true for local development only."
        )


def verify_service_token(
    token: Optional[str],
    method: str,
    path: str,
    secret: Optional[str] = None,
    max_skew_seconds: int = 300,
    remote_addr: Optional[str] = None,
) -> Tuple[bool, str]:
    """
    Verifies X-AI-Service-Token (`v1.<epoch>.<hex hmac-sha256>`).

    Fails closed: with no AI_SERVICE_SECRET configured every request is rejected, except when
    AI_SERVICE_ALLOW_INSECURE_LOCAL is set *and* the caller is on loopback. Behind Render's proxy
    the remote address is never loopback, so the dev flag cannot open a deployed service.
    """
    configured_secret = (secret if secret is not None else configured_service_secret()).strip()

    if not configured_secret:
        if insecure_local_mode_enabled() and remote_addr in _LOOPBACK_ADDRS:
            return True, "INSECURE_LOCAL_DEV"
        return False, "AI_SERVICE_SECRET_MISSING"

    if not token or not token.strip():
        return False, "MISSING_TOKEN"

    candidate = token.strip()
    if not candidate.startswith("v1."):
        # Raw shared-secret bearer tokens are not accepted: they carry no timestamp and replay forever.
        return False, "INVALID_TOKEN"

    parts = candidate.split(".", 2)
    if len(parts) != 3:
        return False, "MALFORMED_HMAC_TOKEN"
    _, ts_raw, provided_sig = parts
    try:
        ts = int(ts_raw)
    except ValueError:
        return False, "INVALID_TIMESTAMP"

    if abs(int(time.time()) - ts) > max_skew_seconds:
        return False, "EXPIRED_TOKEN"

    expected = compute_hmac_token(configured_secret, method, path, timestamp=ts).split(".", 2)[2]
    if hmac.compare_digest(provided_sig.lower(), expected.lower()):
        return True, "HMAC_VERIFIED"
    return False, "INVALID_HMAC_SIGNATURE"


def scrub_pii(text: Optional[str], known_names: Optional[List[str]] = None) -> Tuple[str, List[str]]:
    """Removes COPPA-sensitive PII (emails, phones, API keys, addresses, child names) before LLM prompts/logs."""
    if not text:
        return "", []

    redactions: List[str] = []
    cleaned = text

    if _EMAIL_RE.search(cleaned):
        cleaned = _EMAIL_RE.sub("[REDACTED_EMAIL]", cleaned)
        redactions.append("EMAIL")

    if _PHONE_RE.search(cleaned):
        cleaned = _PHONE_RE.sub("[REDACTED_PHONE]", cleaned)
        redactions.append("PHONE")

    if _API_KEY_RE.search(cleaned):
        cleaned = _API_KEY_RE.sub("[REDACTED_KEY]", cleaned)
        redactions.append("API_KEY")

    if _ADDRESS_RE.search(cleaned):
        cleaned = _ADDRESS_RE.sub("[REDACTED_ADDRESS]", cleaned)
        redactions.append("ADDRESS")

    if _NAME_DISCLOSURE_RE.search(cleaned):
        cleaned = _NAME_DISCLOSURE_RE.sub("my name is [CHILD]", cleaned)
        redactions.append("SELF_DISCLOSED_NAME")

    if _LOCATION_DISCLOSURE_RE.search(cleaned):
        cleaned = _LOCATION_DISCLOSURE_RE.sub("I live at [REDACTED_ADDRESS]", cleaned)
        redactions.append("SELF_DISCLOSED_LOCATION")

    if known_names:
        for name in known_names:
            candidate = (name or "").strip()
            if len(candidate) >= 2:
                pattern = re.compile(rf"\b{re.escape(candidate)}\b", re.IGNORECASE)
                if pattern.search(cleaned):
                    cleaned = pattern.sub("[CHILD]", cleaned)
                    if "KNOWN_NAME" not in redactions:
                        redactions.append("KNOWN_NAME")

    return cleaned, redactions


def escape_prompt_delimiters(text: Optional[str]) -> str:
    """Neutralizes XML/prompt delimiter tags in untrusted inputs."""
    if not text:
        return ""
    return _DELIMITER_TAG_RE.sub(lambda m: f"[{m.group(1)}]", text)


def detect_prompt_injection(text: Optional[str]) -> Optional[str]:
    if not text:
        return None
    for pat in _INJECTION_PATTERNS:
        if pat.search(text):
            return "PROMPT_INJECTION"
    return None


def detect_unsafe_or_offtopic(text: Optional[str], child_scope: bool = False) -> Optional[str]:
    if not text:
        return None
    for pat in _UNSAFE_CONTENT_PATTERNS:
        if pat.search(text):
            return "UNSAFE_CONTENT"
    if child_scope:
        for pat in _OFF_TOPIC_PATTERNS:
            if pat.search(text):
                return "OFF_TOPIC_CHILD_SAFETY"
    return None


def sanitize_and_guard_input(
    text: Optional[str],
    known_names: Optional[List[str]] = None,
    child_scope: bool = False,
) -> Dict[str, Any]:
    """
    Runs full input defense:
    1. Injection detection
    2. Unsafe / off-topic detection
    3. Zero-PII scrubbing
    4. Delimiter escaping
    """
    raw = (text or "").strip()
    injection = detect_prompt_injection(raw)
    if injection:
        return {
            "blocked": True,
            "status": "GUARDRAIL_BLOCKED",
            "reasonCode": injection,
            "safeMessage": "Let's stay focused on our learning step together!",
            "sanitizedText": "",
            "redactions": [],
        }

    unsafe = detect_unsafe_or_offtopic(raw, child_scope=child_scope)
    if unsafe:
        return {
            "blocked": True,
            "status": "GUARDRAIL_BLOCKED",
            "reasonCode": unsafe,
            "safeMessage": "Let's stick to reading, writing, and math practice on MySlate!",
            "sanitizedText": "",
            "redactions": [],
        }

    scrubbed, redactions = scrub_pii(raw, known_names=known_names)
    escaped = escape_prompt_delimiters(scrubbed)
    return {
        "blocked": False,
        "status": "OK",
        "reasonCode": None,
        "safeMessage": "",
        "sanitizedText": escaped,
        "redactions": redactions,
    }


def validate_child_output(
    reply: Optional[str],
    mode: str = "HINT",
    correct_answer: Optional[str] = None,
    age_band: str = "6-8",
) -> Dict[str, Any]:
    """
    Ensures tutor output is safe and age-appropriate for ages 4-9:
    - Removes external URLs
    - Prevents answer spoilers when mode == 'HINT'
    - Softens harsh words and trims overly long explanations for K-3 readers
    """
    text = (reply or "").strip()
    if not text:
        text = "Good try! Let's look at one small step together."

    url_removed = False
    if _URL_RE.search(text):
        text = _URL_RE.sub("", text).strip()
        url_removed = True
        if not text:
            text = "Let's practice this right here on your slate together!"

    for harsh, gentle in _HARSH_PHRASES:
        text = re.sub(re.escape(harsh), gentle, text, flags=re.IGNORECASE)

    spoiler_prevented = False
    ans = (correct_answer or "").strip()
    if mode.upper() == "HINT" and ans:
        escaped_ans = re.escape(ans)
        explicit_leak = re.compile(
            rf"(?:the\s+(?:correct\s+)?answer\s+is|equals|is\s+equal\s+to)\s*['\"]?{escaped_ans}['\"]?",
            re.IGNORECASE,
        )
        standalone_leak = (
            re.compile(rf"(?<![A-Za-z0-9]){escaped_ans}(?![A-Za-z0-9])", re.IGNORECASE)
            if len(ans) >= 2
            else None
        )
        if explicit_leak.search(text) or (standalone_leak and standalone_leak.search(text)):
            spoiler_prevented = True
            text = (
                "You're super close! Take it one small step at a time and double-check each part before answering."
            )

    # Bound sentence count for young children (ages 4-6: max 3 sentences, 7-9: max 4 sentences)
    max_sentences = 3 if str(age_band).startswith("4") or str(age_band).startswith("5") else 4
    sentences = [s.strip() for s in re.split(r"(?<=[.!?])\s+", text) if s.strip()]
    if len(sentences) > max_sentences:
        text = " ".join(sentences[:max_sentences])

    return {
        "text": text,
        "urlRemoved": url_removed,
        "spoilerPrevented": spoiler_prevented,
    }
