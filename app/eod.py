from dataclasses import dataclass
from datetime import datetime, time, timedelta
import json
import re
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.ai import AI_SOURCE, FALLBACK_SOURCE, AIService, _extract_json_object
from app.classifier import CATEGORIES, PRIORITIES
from app.models import Notification
from app.privacy import redact_text
from app.schemas import (
    CallLogEntry,
    CallLogItem,
    EodSummary,
    EodSummaryResponse,
    NextStep,
)
from app.utils import to_naive_utc, utcnow, utcnow_naive

_PRIORITY_RANK = {"high": 0, "medium": 1, "low": 2}
_PHONE_PATTERN = re.compile(r"(?<![A-Za-z0-9])\+?\d[\d\s().-]{7,}\d(?![A-Za-z0-9])")


@dataclass(frozen=True)
class SanitizedCallLog:
    text: str
    contact: str
    kind: str
    missed: bool
    duration_seconds: int


def _scrub_phone_numbers(text: str) -> str:
    def replace(match: re.Match[str]) -> str:
        value = match.group(0)
        if sum(char.isdigit() for char in value) < 10:
            return value
        return "[REDACTED_PHONE]"

    return _PHONE_PATTERN.sub(replace, text)


def _safe_text(value: Any, *, limit: int = 500) -> str:
    if value is None:
        return ""
    text = str(value).strip()
    if not text:
        return ""
    return _scrub_phone_numbers(redact_text(text))[:limit].strip()


def _first_value(data: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for key in keys:
        if key in data and data[key] is not None:
            return data[key]
    return None


def _as_duration(value: Any) -> int:
    if isinstance(value, bool):
        return 0
    if isinstance(value, (int, float)):
        return max(0, int(value))
    if isinstance(value, str):
        match = re.search(r"\d+", value)
        if match:
            return max(0, int(match.group(0)))
    return 0


def _sanitize_call_log(item: CallLogItem) -> SanitizedCallLog:
    if isinstance(item, str):
        text = _safe_text(item, limit=500) or "Call log entry"
        lower = text.lower()
        missed = any(word in lower for word in ("missed", "unanswered", "declined"))
        kind = "missed" if missed else "call"
        contact = text
        return SanitizedCallLog(
            text=text,
            contact=contact,
            kind=kind,
            missed=missed,
            duration_seconds=0,
        )

    extra = dict(getattr(item, "model_extra", None) or {})
    data: dict[str, Any] = {**extra, **item.model_dump(exclude_none=True)}
    raw_text = _first_value(data, ("text", "summary", "description", "note", "notes"))
    contact_raw = _first_value(
        data,
        (
            "contact_name",
            "contact",
            "name",
            "display_name",
            "caller",
            "title",
        ),
    )
    contact = _safe_text(contact_raw, limit=120)
    kind_raw = _first_value(
        data, ("call_type", "direction", "type", "status", "action")
    )
    kind = _safe_text(kind_raw, limit=32).lower()
    duration = _as_duration(
        _first_value(data, ("duration_seconds", "duration", "seconds"))
    )
    timestamp = _safe_text(
        _first_value(data, ("timestamp", "time", "date", "received_at")), limit=80
    )
    has_number = any(
        data.get(key) not in (None, "")
        for key in (
            "phone_number",
            "number",
            "phone",
            "caller_number",
            "address",
        )
    )

    lower_bits = " ".join(
        part for part in (kind, _safe_text(raw_text, limit=300)) if part
    ).lower()
    missed = any(
        word in lower_bits for word in ("missed", "unanswered", "declined", "rejected")
    )

    label = {
        "missed": "Missed call",
        "incoming": "Incoming call",
        "incoming_type": "Incoming call",
        "outgoing": "Outgoing call",
        "outgoing_type": "Outgoing call",
        "rejected": "Rejected call",
        "blocked": "Blocked call",
        "voicemail": "Voicemail",
        "answered": "Answered call",
        "declined": "Declined call",
        "unanswered": "Unanswered call",
    }.get(kind, "Call")
    if missed and label == "Call":
        label = "Missed call"

    if raw_text:
        text = _safe_text(raw_text, limit=500)
        if contact and contact.lower() not in text.lower():
            text = f"{label} with {contact}: {text}"
        if has_number and "[REDACTED_PHONE]" not in text:
            text = f"{text} ([REDACTED_PHONE])"
    else:
        target = contact or "unknown contact"
        pieces = [f"{label} with {target}"]
        if has_number:
            pieces.append("([REDACTED_PHONE])")
        if duration > 0:
            pieces.append(f"({duration}s)")
        if timestamp:
            pieces.append(f"at {timestamp}")
        text = " ".join(pieces)
    text = _safe_text(text, limit=500) or "Call log entry"
    contact = contact or "unknown caller"
    return SanitizedCallLog(
        text=text,
        contact=contact,
        kind=kind or ("missed" if missed else "call"),
        missed=missed,
        duration_seconds=duration,
    )


def sanitize_call_logs(call_logs: list[CallLogItem] | None) -> list[SanitizedCallLog]:
    if not call_logs:
        return []
    return [_sanitize_call_log(item) for item in call_logs[:200]]


def _today_bounds(now: datetime | None = None) -> tuple[datetime, datetime, str]:
    current = to_naive_utc(now) if now is not None else utcnow_naive()
    day_start = datetime.combine(current.date(), time.min)
    day_end = day_start + timedelta(days=1)
    return day_start, day_end, current.date().isoformat()


def todays_notifications(
    session: Session, *, now: datetime | None = None
) -> list[Notification]:
    day_start, day_end, _ = _today_bounds(now)
    query = (
        select(Notification)
        .where(Notification.received_at >= day_start)
        .where(Notification.received_at < day_end)
        .order_by(Notification.received_at.desc(), Notification.id.desc())
    )
    return list(session.scalars(query).all())


def _notification_title(notification: Notification) -> str:
    title = _safe_text(notification.title, limit=160)
    return title or "(no title)"


def _notification_app(notification: Notification) -> str:
    return _safe_text(notification.app_name, limit=80) or "Unknown app"


def _deterministic_next_steps(
    notifications: list[Notification],
    call_logs: list[SanitizedCallLog],
) -> list[NextStep]:
    steps: list[NextStep] = []
    seen: set[str] = set()

    def add(step: NextStep) -> None:
        key = step.action.lower()
        if key not in seen and step.action.strip():
            seen.add(key)
            steps.append(step)

    for call in call_logs:
        if call.missed:
            contact = _safe_text(call.contact, limit=120) or "unknown caller"
            add(
                NextStep(
                    priority="high",
                    title=f"Return missed call to {contact}",
                    action=f"Return missed call to {contact}.",
                    reason=_safe_text(call.text, limit=240),
                    category="call",
                    source="call_log",
                )
            )

    unread = [item for item in notifications if not item.is_read]
    unread.sort(
        key=lambda item: (
            _PRIORITY_RANK.get(item.priority, 1),
            -item.received_at.timestamp(),
        )
    )
    for item in unread:
        if len(steps) >= 6:
            break
        title = _notification_title(item)
        app_name = _notification_app(item)
        category = item.category
        priority = item.priority if item.priority in _PRIORITY_RANK else "medium"
        if priority == "low" and category in ("promotions", "system", "other"):
            continue
        if category == "urgent" or priority == "high":
            if category == "finance":
                action = f"Review payment or finance alert: {title} ({app_name})."
            elif category == "work":
                action = f"Follow up on urgent work item: {title} ({app_name})."
            else:
                action = f"Review high-priority notification: {title} ({app_name})."
        elif category == "finance":
            action = f"Check finance notification: {title} ({app_name})."
        elif category == "work":
            action = f"Follow up on work notification: {title} ({app_name})."
        elif category == "social":
            action = f"Respond to message: {title} ({app_name})."
        elif category == "system":
            action = f"Check system notice: {title} ({app_name})."
        else:
            action = f"Review notification: {title} ({app_name})."
        add(
            NextStep(
                priority=priority,
                title=action.rstrip("."),
                action=action,
                reason=f"{item.category} notification from {app_name}",
                category=category,
                source="notification",
                notification_id=item.id,
            )
        )

    for call in call_logs:
        if call.missed:
            continue
        if len(steps) >= 6:
            break
        contact = _safe_text(call.contact, limit=120) or "unknown caller"
        add(
            NextStep(
                priority="medium",
                title=f"Follow up on call with {contact}",
                action=f"Follow up on call with {contact}.",
                reason=_safe_text(call.text, limit=240),
                category="call",
                source="call_log",
            )
        )
        break

    remaining_unread = len(unread) - sum(
        1 for step in steps if step.source == "notification"
    )
    if remaining_unread > 0 and len(steps) < 8:
        add(
            NextStep(
                priority="low",
                title="Review remaining unread notifications",
                action=f"Review {remaining_unread} remaining unread notification(s).",
                reason="Unread notifications left at end of day.",
                category="other",
                source="summary",
            )
        )
    if not steps and notifications:
        add(
            NextStep(
                priority="low",
                title="No urgent follow-ups",
                action="No urgent follow-ups; review today's notifications if needed.",
                reason="All notifications were handled or low priority.",
                category="other",
                source="summary",
            )
        )

    steps.sort(key=lambda step: _PRIORITY_RANK.get(step.priority, 1))
    return steps[:8]


def _deterministic_summary(
    *,
    date_str: str,
    notifications: list[Notification],
    call_logs: list[SanitizedCallLog],
    counts_by_category: dict[str, int],
    counts_by_priority: dict[str, int],
    unread: int,
) -> str:
    if not notifications and not call_logs:
        return f"No notifications or call logs to summarize for {date_str}."

    parts: list[str] = []
    if notifications:
        high = counts_by_priority.get("high", 0)
        parts.append(
            f"You received {len(notifications)} notification(s) today: "
            f"{high} high priority and {unread} unread."
        )
        highlights: list[str] = []
        for item in notifications[:3]:
            title = _notification_title(item)
            app_name = _notification_app(item)
            highlights.append(f"{title} from {app_name}")
        if highlights:
            parts.append("Top items: " + "; ".join(highlights) + ".")
        active_categories = [
            f"{name} ({count})"
            for name, count in counts_by_category.items()
            if count
        ]
        if active_categories:
            parts.append("Categories: " + ", ".join(active_categories) + ".")
    else:
        parts.append("No notifications were recorded today.")

    if call_logs:
        missed = sum(1 for call in call_logs if call.missed)
        missing_suffix = f", including {missed} missed" if missed else ""
        parts.append(f"{len(call_logs)} call log(s) were included{missing_suffix}.")
    return " ".join(parts)


def _fallback_steps_as_dicts(steps: list[NextStep]) -> list[dict[str, Any]]:
    return [step.model_dump() for step in steps]


def _normalize_ai_next_steps(
    raw_steps: Any, fallback: list[NextStep]
) -> list[NextStep]:
    if not isinstance(raw_steps, list):
        return fallback
    steps: list[NextStep] = []
    for raw in raw_steps[:12]:
        if isinstance(raw, str):
            action = _safe_text(raw, limit=300)
            priority = "medium"
            reason = ""
            title = action.rstrip(".")
            category = None
        elif isinstance(raw, dict):
            action_raw = _first_value(
                raw, ("action", "step", "task", "title", "text", "description")
            )
            action = _safe_text(action_raw, limit=300)
            raw_priority = str(raw.get("priority", "medium")).strip().lower()
            priority = raw_priority if raw_priority in _PRIORITY_RANK else "medium"
            reason = _safe_text(
                _first_value(raw, ("reason", "detail", "details", "why")), limit=240
            )
            title = _safe_text(
                _first_value(raw, ("title", "action", "task")), limit=160
            ) or action.rstrip(".")
            raw_category = raw.get("category")
            category = (
                _safe_text(raw_category, limit=32) if raw_category is not None else None
            )
        else:
            continue
        if not action:
            continue
        steps.append(
            NextStep(
                priority=priority,
                title=title,
                action=action,
                reason=reason,
                category=category,
                source="ai",
            )
        )
    if not steps:
        return fallback
    steps.sort(key=lambda step: _PRIORITY_RANK.get(step.priority, 1))
    return steps[:8]


def _ai_eod_summary(
    *,
    date_str: str,
    notifications: list[Notification],
    call_logs: list[SanitizedCallLog],
    deterministic_steps: list[NextStep],
    ai_service: AIService | None,
) -> tuple[str, list[NextStep], str] | None:
    if ai_service is None or not ai_service.available:
        return None

    notification_lines: list[str] = []
    for item in notifications[:40]:
        notification_lines.append(
            "- "
            f"[{item.category}/{item.priority}] {_notification_title(item)} "
            f"from {_notification_app(item)}: "
            f"{_safe_text(item.body, limit=240)}"
        )
    call_lines = [f"- {call.text}" for call in call_logs[:40]]
    user_content = (
        f"Date: {date_str}\n"
        f"Notifications today: {len(notifications)}\n"
        f"Call logs today: {len(call_logs)}\n"
        "Notifications:\n"
        + ("\n".join(notification_lines) if notification_lines else "None")
        + "\nCall logs:\n"
        + ("\n".join(call_lines) if call_lines else "None")
        + "\nRespond with strict JSON only using keys: "
        '"summary" (a concise 2-4 sentence end-of-day summary) and '
        '"next_steps" (an array of objects with priority high|medium|low, '
        'action, and reason). Prioritize high-impact follow-ups and missed calls.'
    )
    messages = [
        {
            "role": "system",
            "content": (
                "You write end-of-day summaries for a privacy-first notification "
                "copilot. Summarize only the provided redacted items, do not invent "
                "facts, and never include secrets, codes, account numbers, or full "
                "phone numbers. Return strict JSON only."
            ),
        },
        {"role": "user", "content": user_content},
    ]
    try:
        raw = ai_service.complete_text(messages, temperature=0.2, max_tokens=600)
        data = _extract_json_object(raw)
    except Exception:
        return None

    summary_value = data.get("summary")
    if summary_value is None:
        summary_value = data.get("eod_summary")
    if isinstance(summary_value, dict):
        summary_value = summary_value.get("summary") or summary_value.get("text")
    summary = _safe_text(summary_value, limit=2000).strip('"').strip()
    if not summary:
        return None

    raw_steps = data.get("next_steps")
    if raw_steps is None:
        raw_steps = data.get("nextSteps")
    if raw_steps is None and isinstance(data.get("eod_summary"), dict):
        raw_steps = data["eod_summary"].get("next_steps")
    steps = _normalize_ai_next_steps(raw_steps, deterministic_steps)
    return summary, steps, AI_SOURCE


def build_eod_summary(
    session: Session,
    *,
    call_logs: list[CallLogItem] | None = None,
    ai_service: AIService | None = None,
    now: datetime | None = None,
) -> EodSummaryResponse:
    notifications = todays_notifications(session, now=now)
    sanitized_calls = sanitize_call_logs(call_logs)
    day_start, _, date_str = _today_bounds(now)
    generated_at = utcnow()

    counts_by_category = {name: 0 for name in CATEGORIES}
    counts_by_priority = {name: 0 for name in PRIORITIES}
    unread = 0
    for item in notifications:
        counts_by_category[item.category] = counts_by_category.get(item.category, 0) + 1
        counts_by_priority[item.priority] = counts_by_priority.get(item.priority, 0) + 1
        if not item.is_read:
            unread += 1

    high_priority = counts_by_priority.get("high", 0)
    deterministic_steps = _deterministic_next_steps(notifications, sanitized_calls)
    deterministic_summary = _deterministic_summary(
        date_str=date_str,
        notifications=notifications,
        call_logs=sanitized_calls,
        counts_by_category=counts_by_category,
        counts_by_priority=counts_by_priority,
        unread=unread,
    )

    summary_text = deterministic_summary
    next_steps = deterministic_steps
    source = FALLBACK_SOURCE
    ai_result = _ai_eod_summary(
        date_str=date_str,
        notifications=notifications,
        call_logs=sanitized_calls,
        deterministic_steps=deterministic_steps,
        ai_service=ai_service,
    )
    if ai_result is not None:
        summary_text, next_steps, source = ai_result

    highlights = [
        f"{_notification_title(item)} from {_notification_app(item)}"
        for item in notifications[:5]
    ]
    call_log_texts = [call.text for call in sanitized_calls[:20]]
    used_ai = source == AI_SOURCE

    eod_summary = EodSummary(
        summary=summary_text,
        text=summary_text,
        source=source,
        used_ai=used_ai,
        date=date_str,
        total_notifications=len(notifications),
        total=len(notifications),
        unread=unread,
        high_priority=high_priority,
        counts_by_category=counts_by_category,
        counts_by_priority=counts_by_priority,
        call_logs_count=len(sanitized_calls),
        call_log_count=len(sanitized_calls),
        call_logs=call_log_texts,
        highlights=highlights,
    )
    return EodSummaryResponse(
        generated_at=generated_at,
        date=date_str,
        eod_summary=eod_summary,
        next_steps=next_steps,
        summary_source=source,
        used_ai=used_ai,
    )
