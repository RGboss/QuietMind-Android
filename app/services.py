from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.ai import AIService, AI_SOURCE, summarize_digest
from app.classifier import CATEGORIES, PRIORITIES
from app.models import Notification
from app.schemas import DigestResponse, NotificationOut
from app.utils import utcnow


def _apply_filters(
    query,
    *,
    since: datetime | None = None,
    category: str | None = None,
    priority: str | None = None,
    app_name: str | None = None,
    unread_only: bool = False,
):
    if since is not None:
        query = query.where(Notification.received_at >= since)
    if category is not None:
        query = query.where(Notification.category == category)
    if priority is not None:
        query = query.where(Notification.priority == priority)
    if app_name is not None:
        query = query.where(
            func.lower(Notification.app_name) == app_name.strip().lower()
        )
    if unread_only:
        query = query.where(Notification.is_read.is_(False))
    return query


def list_notifications(
    session: Session,
    *,
    since: datetime | None = None,
    category: str | None = None,
    priority: str | None = None,
    app_name: str | None = None,
    unread_only: bool = False,
    limit: int = 50,
) -> list[Notification]:
    query = _apply_filters(
        select(Notification),
        since=since,
        category=category,
        priority=priority,
        app_name=app_name,
        unread_only=unread_only,
    )
    query = query.order_by(
        Notification.received_at.desc(), Notification.id.desc()
    ).limit(limit)
    return list(session.scalars(query).all())


def build_digest(
    session: Session,
    *,
    since: datetime | None = None,
    category: str | None = None,
    priority: str | None = None,
    app_name: str | None = None,
    unread_only: bool = False,
    limit: int = 50,
    ai_service: AIService | None = None,
) -> DigestResponse:
    query = _apply_filters(
        select(Notification),
        since=since,
        category=category,
        priority=priority,
        app_name=app_name,
        unread_only=unread_only,
    )
    rows = list(
        session.scalars(
            query.order_by(Notification.received_at.desc(), Notification.id.desc())
        ).all()
    )

    counts_by_category = {name: 0 for name in CATEGORIES}
    counts_by_priority = {name: 0 for name in PRIORITIES}
    unread = 0

    for row in rows:
        counts_by_category[row.category] = counts_by_category.get(row.category, 0) + 1
        counts_by_priority[row.priority] = counts_by_priority.get(row.priority, 0) + 1
        if not row.is_read:
            unread += 1

    items = [NotificationOut.model_validate(row) for row in rows[:limit]]

    digest = DigestResponse(
        generated_at=utcnow(),
        total=len(rows),
        unread=unread,
        counts_by_category=counts_by_category,
        counts_by_priority=counts_by_priority,
        items=items,
    )
    summary = summarize_digest(digest, ai_service=ai_service)
    return digest.model_copy(
        update={
            "summary": summary.summary,
            "summary_source": summary.source,
            "summary_used_ai": summary.source == AI_SOURCE,
        }
    )
