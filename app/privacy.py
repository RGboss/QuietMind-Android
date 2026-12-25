from dataclasses import dataclass, field
import re
from typing import Any, Mapping

REDACTED_OTP = "[REDACTED_OTP]"
REDACTED_CARD = "[REDACTED_CARD]"
REDACTED_CVV = "[REDACTED_CVV]"
REDACTED_BANK_ACCOUNT = "[REDACTED_BANK_ACCOUNT]"
REDACTED_TOKEN = "[REDACTED_TOKEN]"

PLACEHOLDERS: dict[str, str] = {
    "otp": REDACTED_OTP,
    "card": REDACTED_CARD,
    "cvv": REDACTED_CVV,
    "bank_account": REDACTED_BANK_ACCOUNT,
    "token": REDACTED_TOKEN,
}

_OTP_LABEL = (
    r"(?:otp|o-t-p|one[-\s]?time(?:\s+(?:password|passcode|pin|code))?|"
    r"verification\s+code|verify\s+code|authentication\s+code|auth\s+code|"
    r"confirmation\s+code|login\s+code|sign[-\s]?in\s+code|2fa\s+code|"
    r"mfa\s+code|passcode|security\s+code|your\s+code)"
)

_CVV_LABEL = (
    r"(?:cvv2?|cvc2?|csc|card\s+security\s+code|"
    r"card\s+verification\s+(?:code|value))"
)

_BANK_LABEL = (
    r"(?:bank\s+)?(?:account\s*(?:number|no\.?|num(?:ber)?)?|"
    r"acct(?:\s*(?:number|no\.?|num))?|a/c)"
)

_SECRET_LABEL = (
    r"(?:api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|"
    r"session[_-]?token|client[_-]?secret|secret[_-]?key|private[_-]?key|"
    r"token|secret|password|passwd|pwd|pin)"
)

_UNAVAILABLE_SECRET_VALUES = r"(?!expired\b|invalid\b|missing\b|required\b|valid\b|active\b|empty\b|blank\b|correct\b)"

_RULES: list[tuple[str, re.Pattern[str], str]] = [
    (
        "token",
        re.compile(
            r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----",
            re.DOTALL,
        ),
        "",
    ),
    (
        "token",
        re.compile(
            rf"(?i)\b{_SECRET_LABEL}\b\s*(?:is|:|=)\s*(?P<quote>[\"'])(?P<value>[^\"']{{3,}})(?P=quote)"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            rf"(?i)\b{_SECRET_LABEL}\b\s*(?:is|:|=)\s*{_UNAVAILABLE_SECRET_VALUES}(?P<value>[^\s\"',;]{{3,}})"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?i)\b(?:Bearer|Basic)\s+(?P<value>[A-Za-z0-9._~+/=-]{8,})"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,})(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>(?:sk|pk|rk)[-_](?:live|test|proj)?[-_]?[A-Za-z0-9_-]{8,})(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{12,})(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>github_pat_[A-Za-z0-9_]{16,})(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>xox[baprs]-[A-Za-z0-9-]{10,})(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>(?:AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{20,}))(?![A-Za-z0-9_-])"
        ),
        "value",
    ),
    (
        "token",
        re.compile(
            r"(?i)(?:[?&](?:token|access_token|api_key|key|secret|password|signature|sig)=)[^&\s\"']+"
        ),
        "",
    ),
    (
        "token",
        re.compile(
            r"(?<![A-Za-z0-9_-])(?P<value>(?=[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-]))(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{32,})"
        ),
        "value",
    ),
    (
        "cvv",
        re.compile(
            rf"(?i)\b{_CVV_LABEL}(?![A-Za-z])(?:\s*code)?\s*(?:is\s*)?(?::|=|#|-)?\s*(?P<value>\d{{3,4}})(?!\d)"
        ),
        "value",
    ),
    (
        "otp",
        re.compile(
            rf"(?i)\b{_OTP_LABEL}(?![A-Za-z])(?:\s*code)?\s*(?:is\s*)?(?::|=|#|-)?\s*(?P<value>\d(?:[ -]?\d){{3,7}})(?!\d)"
        ),
        "value",
    ),
    (
        "otp",
        re.compile(
            rf"(?i)\b(?P<value>\d(?:[ -]?\d){{3,7}})\s+(?:is\s+)?(?:your\s+)?{_OTP_LABEL}\b"
        ),
        "value",
    ),
    (
        "bank_account",
        re.compile(
            rf"(?i)\b{_BANK_LABEL}(?![A-Za-z])\.?\s*(?:is\s*)?(?::|=|#|-)?\s*(?P<value>\d[\d -]{{4,24}}\d)\b"
        ),
        "value",
    ),
    (
        "bank_account",
        re.compile(
            r"(?i)(?<![A-Za-z0-9])(?P<value>[A-Z]{2}\d{2}(?:\s?[A-Z0-9]{2,4}){2,8})(?![A-Za-z0-9])"
        ),
        "value",
    ),
    (
        "card",
        re.compile(
            r"(?<![\dA-Za-z])(?P<value>\d(?:[ -]?\d){11,18})(?![\dA-Za-z])"
        ),
        "value",
    ),
]


@dataclass(frozen=True)
class RedactionResult:
    text: str
    counts: dict[str, int] = field(default_factory=dict)

    @property
    def redacted(self) -> bool:
        return self.total > 0

    @property
    def total(self) -> int:
        return sum(self.counts.values())


def _digit_count(value: str) -> int:
    return sum(char.isdigit() for char in value)


def _valid_rule_match(kind: str, value: str) -> bool:
    digits = _digit_count(value)
    if kind == "card":
        return 13 <= digits <= 19
    if kind == "bank_account":
        if value[:2].isalpha():
            compact = re.sub(r"\s+", "", value)
            return 15 <= len(compact) <= 34
        return 6 <= digits <= 18
    if kind == "cvv":
        return 3 <= digits <= 4
    if kind == "otp":
        return 4 <= digits <= 8
    return True


def _replace_group(
    text: str,
    pattern: re.Pattern[str],
    kind: str,
    group: str,
    counts: dict[str, int],
) -> str:
    placeholder = PLACEHOLDERS[kind]

    def replace(match: re.Match[str]) -> str:
        if group == "":
            value = match.group(0)
        else:
            value = match.group(group)
        if not _valid_rule_match(kind, value):
            return match.group(0)
        start, end = match.span(group if group else 0)
        whole = match.group(0)
        offset_start = start - match.start()
        offset_end = end - match.start()
        replacement = whole[:offset_start] + placeholder + whole[offset_end:]
        if replacement != whole:
            counts[kind] = counts.get(kind, 0) + 1
        return replacement

    return pattern.sub(replace, text)


def redact_text_with_report(text: str) -> RedactionResult:
    if not text:
        return RedactionResult(text=text, counts={})

    redacted = text
    counts: dict[str, int] = {}
    for kind, pattern, group in _RULES:
        redacted = _replace_group(redacted, pattern, kind, group, counts)
    return RedactionResult(text=redacted, counts=counts)


def redact_text(text: str) -> str:
    return redact_text_with_report(text).text


redact = redact_text


def _redact_value_with_counts(value: Any, counts: dict[str, int]) -> Any:
    if isinstance(value, str):
        report = redact_text_with_report(value)
        for kind, count in report.counts.items():
            counts[kind] = counts.get(kind, 0) + count
        return report.text
    if isinstance(value, Mapping):
        return {
            key: _redact_value_with_counts(item, counts)
            for key, item in value.items()
        }
    if isinstance(value, list):
        return [_redact_value_with_counts(item, counts) for item in value]
    if isinstance(value, tuple):
        return tuple(_redact_value_with_counts(item, counts) for item in value)
    return value


def redact_value(value: Any) -> Any:
    return _redact_value_with_counts(value, {})


def redact_messages_with_report(
    messages: list[dict[str, Any]],
) -> tuple[list[dict[str, Any]], RedactionResult]:
    counts: dict[str, int] = {}
    redacted_messages: list[dict[str, Any]] = []
    for message in messages:
        copied = dict(message)
        content = copied.get("content")
        if content is not None:
            copied["content"] = _redact_value_with_counts(content, counts)
        redacted_messages.append(copied)
    return redacted_messages, RedactionResult(text="", counts=counts)


def redact_messages(messages: list[dict[str, Any]]) -> list[dict[str, Any]]:
    redacted, _ = redact_messages_with_report(messages)
    return redacted


def contains_sensitive_data(text: str) -> bool:
    return redact_text_with_report(text).redacted


class PrivacyRedactor:
    def redact(self, text: str) -> str:
        return redact_text(text)

    def redact_with_report(self, text: str) -> RedactionResult:
        return redact_text_with_report(text)

    def redact_value(self, value: Any) -> Any:
        return redact_value(value)
