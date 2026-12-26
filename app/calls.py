import re
from dataclasses import dataclass

_HIGH_RISK_TERMS = (
    "spam",
    "scam",
    "fraud",
    "phishing",
    "telemarketing",
    "telemarketer",
    "robocall",
    "auto warranty",
    "warranty",
    "prize",
    "lottery",
    "sweepstakes",
    "free gift",
    "you won",
    "winner",
    "pre-approved",
    "pre approved",
    "debt relief",
    "crypto",
    "bitcoin",
    "investment opportunity",
    "final notice",
    "act now",
    "limited time offer",
    "promotional",
    "promotion",
    "sales",
    "loan offer",
)

_MEDIUM_RISK_TERMS = (
    "unknown",
    "private",
    "private number",
    "withheld",
    "anonymous",
    "restricted",
    "unavailable",
    "no caller id",
    "blocked",
    "possible spam",
    "suspicious",
)

_TRUSTED_TERMS = (
    "expected",
    "expecting",
    "family",
    "friend",
    "mom",
    "dad",
    "wife",
    "husband",
    "doctor",
    "hospital",
    "clinic",
    "school",
    "delivery",
    "courier",
    "appointment",
    "colleague",
    "coworker",
    "client",
    "work",
    "emergency",
)

_SUGGESTED_REPLIES = {
    "allow": "Hello, how can I help you?",
    "silence": "I can't take your call right now. Please leave a voicemail or send a text message.",
    "reject": "This call was blocked by QuietMind Call Screening.",
}


@dataclass(frozen=True)
class ScreeningDecision:
    screening_action: str
    risk_level: str
    suggested_reply: str


def _contains_any(text: str, terms: tuple[str, ...]) -> bool:
    return any(term in text for term in terms)


def _normalize_number(caller_number: str) -> tuple[str, bool]:
    raw = caller_number.strip().lower()
    looks_private = any(
        token in raw
        for token in ("private", "withheld", "anonymous", "restricted", "unknown", "blocked")
    )
    digits = re.sub(r"[^0-9]", "", raw)
    return digits, looks_private


def screen_call(caller_number: str, caller_name: str, reason: str | None = None) -> ScreeningDecision:
    number = caller_number.strip()
    name = caller_name.strip()
    extra = (reason or "").strip()
    combined = f"{name} {extra}".lower()
    digits, looks_private = _normalize_number(number)

    if _contains_any(combined, _HIGH_RISK_TERMS):
        action = "reject"
        risk = "high"
    elif (
        looks_private
        or not digits
        or len(digits) < 7
        or len(digits) > 15
        or len(set(digits)) <= 2
        or _contains_any(combined, _MEDIUM_RISK_TERMS)
    ):
        if _contains_any(combined, _TRUSTED_TERMS):
            action = "allow"
            risk = "low"
        else:
            action = "silence"
            risk = "medium"
    elif _contains_any(combined, _TRUSTED_TERMS):
        action = "allow"
        risk = "low"
    else:
        action = "allow"
        risk = "low"

    return ScreeningDecision(
        screening_action=action,
        risk_level=risk,
        suggested_reply=_SUGGESTED_REPLIES[action],
    )
