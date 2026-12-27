from fastapi import APIRouter

from app.calls import screen_call
from app.schemas import CallScreenRequest, CallScreenResponse

router = APIRouter(prefix="/calls", tags=["calls"])


@router.post("/screen", response_model=CallScreenResponse)
def screen_incoming_call(payload: CallScreenRequest) -> CallScreenResponse:
    decision = screen_call(
        caller_number=payload.caller_number,
        caller_name=payload.caller_name,
        reason=payload.reason,
    )
    return CallScreenResponse(
        screening_action=decision.screening_action,
        risk_level=decision.risk_level,
        suggested_reply=decision.suggested_reply,
    )
