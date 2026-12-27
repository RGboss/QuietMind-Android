import json
from typing import Any

from fastapi import APIRouter, Body, Depends, Query
from sqlalchemy.orm import Session

from app.ai import AIService
from app.deps import get_ai_service, get_db
from app.eod import build_eod_summary
from app.schemas import CallLogItem, EodSummaryRequest, EodSummaryResponse

router = APIRouter(prefix="/eod", tags=["eod"])


def _expand_call_logs(raw: list[str] | None) -> list[Any]:
    if not raw:
        return []
    items: list[Any] = []
    for entry in raw:
        text = entry.strip()
        if not text:
            continue
        if text.startswith("[") and text.endswith("]"):
            try:
                parsed = json.loads(text)
            except ValueError:
                parsed = None
            if isinstance(parsed, list):
                items.extend(parsed)
                continue
        items.append(text)
    return items


@router.get("/summary", response_model=EodSummaryResponse)
def get_eod_summary(
    call_logs: list[str] | None = Query(default=None),
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> EodSummaryResponse:
    return build_eod_summary(
        db,
        call_logs=_expand_call_logs(call_logs),
        ai_service=ai_service,
    )


@router.post("/summary", response_model=EodSummaryResponse)
def post_eod_summary(
    payload: EodSummaryRequest | list[CallLogItem] | None = Body(default=None),
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> EodSummaryResponse:
    call_logs: list[Any]
    if isinstance(payload, EodSummaryRequest):
        call_logs = list(payload.call_logs)
    elif isinstance(payload, list):
        call_logs = list(payload)
    else:
        call_logs = []
    return build_eod_summary(db, call_logs=call_logs, ai_service=ai_service)
