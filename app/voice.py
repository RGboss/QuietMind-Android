from dataclasses import dataclass, field
import re

from sqlalchemy.orm import Session

from app.ai import AIService
from app.models import Setting
from app.schemas import (
    DigestResponse,
    NotificationOut,
    VoiceCommandResponse,
    VoiceFilter,
)
from app.services import build_digest, list_notifications

MUTED_SETTING_KEY = "notifications_muted"

HELP_PHRASES = (
    "help",
    "what can you do",
    "commands",
    "how does this work",
)
UNMUTE_PHRASES = (
    "unmute",
    "resume notifications",
    "turn notifications on",
    "enable notifications",
    "turn on notifications",
)
MUTE_PHRASES = (
    "mute",
    "silence notifications",
    "pause notifications",
    "do not disturb",
    "stop notifications",
    "disable notifications",
    "turn off notifications",
)
DIGEST_PHRASES = (
    "digest",
    "summarize",
    "summarise",
    "summary",
    "what did i miss",
    "catch me up",
    "brief",
    "overview",
)
LIST_PHRASES = (
    "show",
    "list",
    "read",
    "check",
    "notifications",
    "messages",
)

HIGH_PRIORITY_PHRASES = (
    "urgent",
    "high priority",
    "critical",
    "important",
    "asap",
    "emergency",
)

CATEGORY_PHRASES: dict[str, tuple[str, ...]] = {
    "finance": (
        "finance",
        "financial",
        "payment",
        "payments",
        "invoice",
        "invoices",
        "bank",
        "transaction",
        "transactions",
        "bill",
        "bills",
        "refund",
    ),
    "work": (
        "work",
        "meeting",
        "meetings",
        "project",
        "projects",
        "deadline",
        "deadlines",
        "office",
    ),
    "social": (
        "social",
        "friend",
        "friends",
        "replies",
        "mentions",
    ),
    "promotions": (
        "promo",
        "promotion",
        "promotions",
        "deals",
        "offers",
        "shopping",
        "sales",
        "discounts",
    ),
    "system": (
        "system",
        "update",
        "updates",
        "device",
        "battery",
        "storage",
        "security",
    ),
}


@dataclass
class VoicePlan:
    intent: str
    matched_keywords: list[str] = field(default_factory=list)
    category: str | None = None
    priority: str | None = None
    app_name: str | None = None


def _keyword_matches(text: str, keyword: str) -> bool:
    pattern = rf"(?<![a-z0-9]){re.escape(keyword)}(?![a-z0-9])"
    return re.search(pattern, text) is not None


def _first_match(text: str, phrases: tuple[str, ...]) -> str | None:
    for phrase in phrases:
        if _keyword_matches(text, phrase):
            return phrase
    return None


def _extract_app_name(text: str, context_app: str | None) -> str | None:
    explicit = re.search(r"\bfrom\s+(?:the\s+)?([a-z0-9_-]+)", text)
    if explicit:
        token = explicit.group(1)
        if token in ("this", "here", "my"):
            return context_app
        return token
    if context_app and _first_match(
        text, ("this app", "from here", "current app")
    ):
        return context_app
    return None


def plan_voice_command(text: str, app_name: str | None = None) -> VoicePlan:
    normalized = text.lower().strip()

    for intent, phrases in (
        ("help", HELP_PHRASES),
        ("unmute", UNMUTE_PHRASES),
        ("mute", MUTE_PHRASES),
        ("digest", DIGEST_PHRASES),
        ("list_notifications", LIST_PHRASES),
    ):
        matched = _first_match(normalized, phrases)
        if matched is not None:
            plan = VoicePlan(intent=intent, matched_keywords=[matched])
            if intent in ("digest", "list_notifications"):
                priority_match = _first_match(normalized, HIGH_PRIORITY_PHRASES)
                if priority_match is not None:
                    plan.priority = "high"
                    plan.matched_keywords.append(priority_match)
                for category, category_phrases in CATEGORY_PHRASES.items():
                    category_match = _first_match(normalized, category_phrases)
                    if category_match is not None:
                        plan.category = category
                        plan.matched_keywords.append(category_match)
                        break
                extracted_app = _extract_app_name(normalized, app_name)
                if extracted_app is not None:
                    plan.app_name = extracted_app
                    plan.matched_keywords.append(f"from {extracted_app}")
            return plan

    return VoicePlan(intent="unknown")


def _get_setting(session: Session, key: str) -> str | None:
    row = session.get(Setting, key)
    return row.value if row is not None else None


def _set_setting(session: Session, key: str, value: str) -> None:
    row = session.get(Setting, key)
    if row is None:
        session.add(Setting(key=key, value=value))
    else:
        row.value = value
    session.commit()


def is_muted(session: Session) -> bool:
    return _get_setting(session, MUTED_SETTING_KEY) == "true"


def _digest_spoken(digest: DigestResponse) -> str:
    high = digest.counts_by_priority.get("high", 0)
    return (
        f"You have {digest.total} notification(s), "
        f"{high} high priority, {digest.unread} unread."
    )


def _list_spoken(items: list[NotificationOut]) -> str:
    if not items:
        return "No matching notifications."
    titles = "; ".join(f"{item.title} from {item.app_name}" for item in items[:3])
    suffix = " ..." if len(items) > 3 else ""
    return f"Found {len(items)} matching notification(s): {titles}{suffix}"


def execute_voice_command(
    session: Session,
    *,
    text: str,
    app_name: str | None = None,
    ai_service: AIService | None = None,
) -> VoiceCommandResponse:
    plan = plan_voice_command(text, app_name=app_name)

    if plan.intent == "mute":
        _set_setting(session, MUTED_SETTING_KEY, "true")
        return VoiceCommandResponse(
            intent="mute",
            spoken_response="Notifications muted.",
            muted=True,
            matched_keywords=plan.matched_keywords,
        )

    if plan.intent == "unmute":
        _set_setting(session, MUTED_SETTING_KEY, "false")
        return VoiceCommandResponse(
            intent="unmute",
            spoken_response="Notifications unmuted.",
            muted=False,
            matched_keywords=plan.matched_keywords,
        )

    if plan.intent == "help":
        return VoiceCommandResponse(
            intent="help",
            spoken_response=(
                "Try: 'summarize my notifications', 'show urgent notifications', "
                "'read notifications from Slack', 'mute notifications', "
                "or 'unmute notifications'."
            ),
            muted=is_muted(session),
            matched_keywords=plan.matched_keywords,
        )

    if plan.intent == "digest":
        filters = VoiceFilter(
            category=plan.category,
            priority=plan.priority,
            app_name=plan.app_name,
        )
        digest = build_digest(
            session,
            category=plan.category,
            priority=plan.priority,
            app_name=plan.app_name,
            limit=20,
            ai_service=ai_service,
        )
        return VoiceCommandResponse(
            intent="digest",
            spoken_response=_digest_spoken(digest),
            filters=filters,
            digest=digest,
            muted=is_muted(session),
            matched_keywords=plan.matched_keywords,
        )

    if plan.intent == "list_notifications":
        filters = VoiceFilter(
            category=plan.category,
            priority=plan.priority,
            app_name=plan.app_name,
        )
        rows = list_notifications(
            session,
            category=plan.category,
            priority=plan.priority,
            app_name=plan.app_name,
            limit=20,
        )
        items = [NotificationOut.model_validate(row) for row in rows]
        return VoiceCommandResponse(
            intent="list_notifications",
            spoken_response=_list_spoken(items),
            filters=filters,
            notifications=items,
            muted=is_muted(session),
            matched_keywords=plan.matched_keywords,
        )

    return VoiceCommandResponse(
        intent="unknown",
        spoken_response=(
            "I did not understand that command. Try 'help' for examples."
        ),
        muted=is_muted(session),
        matched_keywords=[],
    )
