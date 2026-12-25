from dataclasses import dataclass
import json
from typing import Any

from app.classifier import CATEGORIES, PRIORITIES
from app.classifier import classify_notification
from app.classifier import ClassificationResult
from app.config import AISettings
from app.llm import CloudLLMClient, LLMCompletion
from app.privacy import redact_text
from app.schemas import DigestResponse

AI_SOURCE = "ai"
FALLBACK_SOURCE = "deterministic_fallback"

TONE_INSTRUCTIONS: dict[str, str] = {
    "professional": "Use a clear, professional, courteous tone.",
    "friendly": "Use a warm, friendly, conversational tone.",
    "casual": "Use a short, casual, natural tone.",
    "concise": "Use the fewest words possible while staying polite and complete.",
}


@dataclass(frozen=True)
class SummaryResult:
    summary: str
    source: str


@dataclass(frozen=True)
class ReplyDraftResult:
    draft: str
    source: str
    tone: str


class AIService:
    def __init__(
        self,
        settings: AISettings | None = None,
        *,
        llm_client: CloudLLMClient | Any | None = None,
    ) -> None:
        self.settings = settings or AISettings.from_env()
        self.llm = llm_client if llm_client is not None else CloudLLMClient(self.settings)

    @property
    def available(self) -> bool:
        if self.llm is None:
            return False
        return bool(getattr(self.llm, "is_available", True))

    def complete_text(
        self,
        messages: list[dict[str, Any]],
        *,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> str:
        complete = self.llm.complete
        try:
            result = complete(
                messages, temperature=temperature, max_tokens=max_tokens
            )
        except TypeError:
            result = complete(messages)
        if isinstance(result, str):
            return result.strip()
        if isinstance(result, LLMCompletion):
            return result.content.strip()
        if isinstance(result, dict):
            content = result.get("content")
            return content.strip() if isinstance(content, str) else ""
        content = getattr(result, "content", None)
        return content.strip() if isinstance(content, str) else ""


def _extract_json_object(raw: str) -> dict[str, Any]:
    cleaned = raw.strip()
    if cleaned.startswith("```"):
        lines = cleaned.splitlines()
        if lines and lines[0].strip().startswith("```"):
            lines = lines[1:]
        if lines and lines[-1].strip().startswith("```"):
            lines = lines[:-1]
        cleaned = "\n".join(lines).strip()
    start = cleaned.find("{")
    end = cleaned.rfind("}")
    if start == -1 or end == -1 or end <= start:
        raise ValueError("No JSON object found")
    parsed = json.loads(cleaned[start : end + 1])
    if not isinstance(parsed, dict):
        raise ValueError("JSON response is not an object")
    return parsed


def _normalize_keywords(value: Any, fallback: list[str]) -> list[str]:
    if not isinstance(value, list):
        return fallback
    keywords: list[str] = []
    for item in value:
        if isinstance(item, str):
            cleaned = item.strip().lower()
            if cleaned and cleaned not in keywords:
                keywords.append(cleaned[:64])
        if len(keywords) >= 12:
            break
    return keywords or fallback


def classify_notification_with_ai(
    *,
    title: str,
    body: str = "",
    app_name: str = "",
    ai_service: AIService | None = None,
) -> ClassificationResult:
    fallback = classify_notification(title=title, body=body, app_name=app_name)
    if ai_service is None or not ai_service.available:
        return fallback

    safe_title = redact_text(title)
    safe_body = redact_text(body)
    safe_app = redact_text(app_name)
    messages = [
        {
            "role": "system",
            "content": (
                "You classify mobile notifications. Choose exactly one category from "
                f"{', '.join(CATEGORIES)} and one priority from {', '.join(PRIORITIES)}. "
                "Respond with strict JSON only using keys category, priority, and "
                "matched_keywords (an array of short lowercase strings)."
            ),
        },
        {
            "role": "user",
            "content": (
                f"App: {safe_app}\nTitle: {safe_title}\nBody: {safe_body}"
            ),
        },
    ]
    try:
        raw = ai_service.complete_text(messages, temperature=0, max_tokens=200)
        data = _extract_json_object(raw)
        category = str(data.get("category", "")).strip().lower()
        if category not in CATEGORIES:
            return fallback
        priority = str(data.get("priority", "")).strip().lower()
        if priority not in PRIORITIES:
            priority = fallback.priority
        keywords = _normalize_keywords(
            data.get("matched_keywords"), fallback.matched_keywords
        )
        return ClassificationResult(
            category=category,
            priority=priority,
            matched_keywords=keywords,
            source=AI_SOURCE,
        )
    except Exception:
        return fallback


classify_notification_ai = classify_notification_with_ai


def _fallback_summary(digest: DigestResponse) -> str:
    if digest.total == 0:
        return "No notifications to summarize."
    high = digest.counts_by_priority.get("high", 0)
    medium = digest.counts_by_priority.get("medium", 0)
    low = digest.counts_by_priority.get("low", 0)
    parts = [
        f"You have {digest.total} notification(s): {high} high priority, "
        f"{medium} medium priority, {low} low priority, and {digest.unread} unread."
    ]
    titles: list[str] = []
    for item in digest.items[:3]:
        title = redact_text(item.title)
        if title:
            titles.append(f"{title} from {redact_text(item.app_name)}")
    if titles:
        parts.append("Top items: " + "; ".join(titles) + ".")
    active_categories = [
        f"{name} ({count})"
        for name, count in digest.counts_by_category.items()
        if count
    ]
    if active_categories:
        parts.append("Categories: " + ", ".join(active_categories) + ".")
    return " ".join(parts)


def summarize_digest(
    digest: DigestResponse,
    ai_service: AIService | None = None,
) -> SummaryResult:
    fallback = SummaryResult(summary=_fallback_summary(digest), source=FALLBACK_SOURCE)
    if ai_service is None or not ai_service.available:
        return fallback

    item_lines: list[str] = []
    for item in digest.items[:15]:
        item_lines.append(
            "- "
            f"[{item.category}/{item.priority}] {redact_text(item.title)} "
            f"from {redact_text(item.app_name)}: {redact_text(item.body)[:300]}"
        )
    user_content = (
        "Create a concise digest summary in 2-3 sentences. Mention the total, "
        "unread count, high-priority count, and the most important themes.\n"
        f"Total: {digest.total}\nUnread: {digest.unread}\n"
        f"Category counts: {digest.counts_by_category}\n"
        f"Priority counts: {digest.counts_by_priority}\n"
        "Notifications:\n" + ("\n".join(item_lines) if item_lines else "None")
    )
    messages = [
        {
            "role": "system",
            "content": (
                "You summarize notification digests for a voice assistant. "
                "Never include secrets or assume actions were taken."
            ),
        },
        {"role": "user", "content": user_content},
    ]
    try:
        raw = ai_service.complete_text(messages, temperature=0.2, max_tokens=220)
        summary = raw.strip().strip('"')
        if summary:
            return SummaryResult(summary=summary[:2000], source=AI_SOURCE)
    except Exception:
        return fallback
    return fallback


def _fallback_reply(
    *,
    title: str,
    app_name: str,
    category: str,
    priority: str,
    context: str,
    tone: str,
) -> str:
    safe_title = redact_text(title) or "your notification"
    safe_app = redact_text(app_name) or "the app"
    safe_context = redact_text(context).strip()

    if tone == "concise":
        base = f'Got it - I will review "{safe_title}" and follow up soon.'
    elif category == "urgent" or priority == "high":
        base = (
            f'Thanks for the urgent update about "{safe_title}". '
            "I am reviewing it now and will take action immediately."
        )
    elif category == "finance":
        base = (
            f'Thanks for the update about "{safe_title}". '
            "I will check the financial details and respond shortly."
        )
    elif category == "work":
        base = (
            f'Thanks for the update on "{safe_title}". '
            "I will review the details and share next steps soon."
        )
    elif category == "social":
        base = f'Thanks for reaching out about "{safe_title}"! I will get back to you soon.'
    elif category == "promotions":
        base = f'Thanks for the offer about "{safe_title}". I will take a look.'
    elif category == "system":
        base = (
            f'Thanks for the system notice about "{safe_title}". '
            "I will check it on my device."
        )
    else:
        base = (
            f'Thanks for the message from {safe_app} about "{safe_title}". '
            "I will follow up shortly."
        )

    if tone == "friendly":
        base = f"Hi! {base}"
    elif tone == "casual":
        base = base.replace("I will", "I'll")
    if safe_context:
        base = f'{base} Regarding "{safe_context}", I will follow up with an update.'
    return base


def draft_reply(
    *,
    title: str,
    body: str = "",
    app_name: str = "",
    category: str = "other",
    priority: str = "low",
    context: str = "",
    tone: str = "professional",
    instructions: str = "",
    ai_service: AIService | None = None,
) -> ReplyDraftResult:
    safe_tone = tone if tone in TONE_INSTRUCTIONS else "professional"
    fallback_text = _fallback_reply(
        title=title,
        app_name=app_name,
        category=category,
        priority=priority,
        context=context,
        tone=safe_tone,
    )
    fallback = ReplyDraftResult(
        draft=fallback_text, source=FALLBACK_SOURCE, tone=safe_tone
    )
    if ai_service is None or not ai_service.available:
        return fallback

    safe_context = redact_text(context)
    safe_instructions = redact_text(instructions)
    user_content = (
        f"Tone: {safe_tone}. {TONE_INSTRUCTIONS[safe_tone]}\n"
        f"App: {redact_text(app_name)}\n"
        f"Notification title: {redact_text(title)}\n"
        f"Notification body: {redact_text(body)[:1000]}\n"
        f"Category: {category}\nPriority: {priority}\n"
        f"Conversation context: {safe_context or 'None'}\n"
        f"Additional instructions: {safe_instructions or 'None'}\n"
        "Write a ready-to-send reply. Return only the reply text."
    )
    messages = [
        {
            "role": "system",
            "content": (
                "You draft context-aware replies to notifications. "
                "Never reveal private codes, account numbers, or credentials."
            ),
        },
        {"role": "user", "content": user_content},
    ]
    try:
        raw = ai_service.complete_text(messages, temperature=0.4, max_tokens=220)
        draft = raw.strip().strip('"')
        draft = redact_text(draft)
        if draft:
            return ReplyDraftResult(draft=draft[:2000], source=AI_SOURCE, tone=safe_tone)
    except Exception:
        return fallback
    return fallback
