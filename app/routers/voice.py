from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.ai import AIService
from app.deps import get_ai_service, get_db
from app.schemas import VoiceCommandRequest, VoiceCommandResponse
from app.voice import execute_voice_command

router = APIRouter(prefix="/voice", tags=["voice"])


@router.post("/command", response_model=VoiceCommandResponse)
def voice_command(
    payload: VoiceCommandRequest,
    db: Session = Depends(get_db),
    ai_service: AIService = Depends(get_ai_service),
) -> VoiceCommandResponse:
    return execute_voice_command(
        db,
        text=payload.text,
        app_name=payload.app_name,
        ai_service=ai_service,
    )
