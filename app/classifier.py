from dataclasses import dataclass
import re

CATEGORIES = (
    "urgent",
    "finance",
    "work",
    "social",
    "promotions",
    "system",
    "other",
)

PRIORITIES = ("high", "medium", "low")

CATEGORY_KEYWORDS: dict[str, tuple[str, ...]] = {
    "urgent": (
        "urgent",
        "asap",
        "immediately",
        "emergency",
        "critical",
        "action required",
        "final notice",
        "expired",
        "alert",
    ),
    "finance": (
        "payment",
        "invoice",
        "bank",
        "transaction",
        "refund",
        "bill",
        "debit",
        "credit",
        "deposit",
        "salary",
        "receipt",
        "charged",
        "purchase",
    ),
    "work": (
        "meeting",
        "calendar",
        "project",
        "client",
        "report",
        "standup",
        "sprint",
        "review",
        "manager",
        "deadline",
    ),
    "social": (
        "replied",
        "liked",
        "commented",
        "mentioned",
        "follow",
        "friend",
        "invitation",
        "tagged",
    ),
    "promotions": (
        "sale",
        "discount",
        "offer",
        "deal",
        "coupon",
        "promo",
        "limited time",
        "free shipping",
        "subscribe",
        "newsletter",
    ),
    "system": (
        "update",
        "battery",
        "storage",
        "installed",
        "permissions",
        "backup",
        "sync",
        "wifi",
        "network",
        "crash",
    ),
}

HIGH_PRIORITY_KEYWORDS = (
    "urgent",
    "asap",
    "immediately",
    "emergency",
    "critical",
    "action required",
    "deadline today",
    "overdue",
    "final notice",
    "suspicious",
    "declined",
    "failed",
    "fraud",
    "alert",
)

MEDIUM_PRIORITY_KEYWORDS = (
    "important",
    "today",
    "tomorrow",
    "reminder",
    "due",
    "confirm",
    "verify",
    "invoice",
    "meeting",
    "interview",
    "delivery",
    "deadline",
    "payment",
    "appointment",
)

LOW_PRIORITY_KEYWORDS = (
    "sale",
    "discount",
    "coupon",
    "promo",
    "newsletter",
    "offer",
    "free shipping",
    "limited time",
    "tip",
    "suggested",
)


@dataclass(frozen=True)
class ClassificationResult:
    category: str
    priority: str
    matched_keywords: list[str]
    source: str = "keyword_fallback"


def _keyword_matches(text: str, keyword: str) -> bool:
    if any(char in keyword for char in "%$#@!?/+-"):
        return keyword in text
    pattern = rf"(?<![a-z0-9]){re.escape(keyword)}(?![a-z0-9])"
    return re.search(pattern, text) is not None


def _matched_keywords(text: str, keywords: tuple[str, ...]) -> list[str]:
    return [keyword for keyword in keywords if _keyword_matches(text, keyword)]


def classify_notification(
    *, title: str, body: str = "", app_name: str = ""
) -> ClassificationResult:
    normalized_title = title.lower()
    normalized_body = body.lower()
    normalized_app = app_name.lower()

    best_category = "other"
    best_score = 0
    best_matches: list[str] = []

    for category in CATEGORIES:
        keywords = CATEGORY_KEYWORDS.get(category, ())
        matches = _matched_keywords(
            f"{normalized_title} {normalized_body} {normalized_app}", keywords
        )
        score = 0
        for keyword in matches:
            if _keyword_matches(normalized_title, keyword) or _keyword_matches(
                normalized_app, keyword
            ):
                score += 2
            if _keyword_matches(normalized_body, keyword):
                score += 1
        if score > best_score:
            best_score = score
            best_category = category
            best_matches = matches

    combined = f"{normalized_title} {normalized_body} {normalized_app}"

    high_matches = _matched_keywords(combined, HIGH_PRIORITY_KEYWORDS)
    medium_matches = _matched_keywords(combined, MEDIUM_PRIORITY_KEYWORDS)
    low_matches = _matched_keywords(combined, LOW_PRIORITY_KEYWORDS)

    if high_matches or best_category == "urgent":
        priority = "high"
        priority_matches = high_matches if high_matches else best_matches
    elif medium_matches or best_category in ("finance", "work", "social"):
        priority = "medium"
        priority_matches = medium_matches
    elif low_matches or best_category in ("promotions", "system", "other"):
        priority = "low"
        priority_matches = low_matches
    else:
        priority = "medium"
        priority_matches = []

    matched_keywords: list[str] = []
    for keyword in best_matches + priority_matches:
        if keyword not in matched_keywords:
            matched_keywords.append(keyword)

    return ClassificationResult(
        category=best_category,
        priority=priority,
        matched_keywords=matched_keywords,
    )
