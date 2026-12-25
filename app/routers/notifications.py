from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy.orm import Session

from app.ai import AIService, AI_SOURCE, classify_notification_with_ai, draft_reply
from app.deps import get_ai_service, get_db
from app.models import Notification
from app.schemas import (
    Category,
    DigestResponse,
    NotificationCreate,
    NotificationOut,
    Priority,
    ReplyDraftRequest,
    ReplyDraftResponse,
)
from app.services import build_digest
from app.utils import to_naive_utc, utcnow_naive

router = APIRouter(prefix="/notifications", tags=["notifications"])


@router.post("/ingest", response_model=NotificationOut, status_code=201)
def ingest_notification(
    payload: NotificationCreate,
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> Notification:
    classification = classify_notification_with_ai(
        title=payload.title,
        body=payload.body,
        app_name=payload.app_name,
        ai_service=ai_service,
    )
    notification = Notification(
        app_name=payload.app_name,
        title=payload.title,
        body=payload.body,
        category=classification.category,
        priority=classification.priority,
        classification_source=classification.source,
        matched_keywords=classification.matched_keywords,
        received_at=payload.received_at or utcnow_naive(),
    )
    db.add(notification)
    db.commit()
    db.refresh(notification)
    return notification


@router.get("/digest", response_model=DigestResponse)
def notification_digest(
    since: datetime | None = Query(default=None),
    category: Category | None = Query(default=None),
    priority: Priority | None = Query(default=None),
    app_name: str | None = Query(default=None, max_length=80),
    unread_only: bool = Query(default=False),
    limit: int = Query(default=50, ge=1, le=200),
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> DigestResponse:
    return build_digest(
        db,
        since=to_naive_utc(since) if since is not None else None,
        category=category,
        priority=priority,
        app_name=app_name,
        unread_only=unread_only,
        limit=limit,
        ai_service=ai_service,
    )


@router.post(
    "/{notification_id}/reply-draft",
    response_model=ReplyDraftResponse,
    response_model_exclude_none=True,
)
@router.post(
    "/{notification_id}/draft-reply",
    response_model=ReplyDraftResponse,
    response_model_exclude_none=True,
    include_in_schema=False,
)
@router.post(
    "/{notification_id}/reply",
    response_model=ReplyDraftResponse,
    response_model_exclude_none=True,
    include_in_schema=False,
)
def notification_reply_draft(
    notification_id: int,
    payload: ReplyDraftRequest | None = None,
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> ReplyDraftResponse:
    notification = db.get(Notification, notification_id)
    if notification is None:
        raise HTTPException(status_code=404, detail="Notification not found")
    request = payload or ReplyDraftRequest()
    result = draft_reply(
        title=notification.title,
        body=notification.body,
        app_name=notification.app_name,
        category=notification.category,
        priority=notification.priority,
        context=request.context,
        tone=request.tone,
        instructions=request.instructions,
        ai_service=ai_service,
    )
    return ReplyDraftResponse(
        notification_id=notification.id,
        draft=result.draft,
        source=result.source,
        tone=result.tone,
        used_ai=result.source == AI_SOURCE,
    )
