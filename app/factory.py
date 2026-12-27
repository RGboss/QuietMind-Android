import os
from typing import Any

from fastapi import FastAPI

from app.ai import AIService
from app.config import AISettings
from app.database import Base, create_database
from app.routers import calls, eod, health, notifications, voice
from app.routers.health import SERVICE_NAME, SERVICE_VERSION


def create_app(
    database_url: str | None = None,
    *,
    ai_settings: AISettings | None = None,
    llm_client: Any | None = None,
) -> FastAPI:
    url = database_url or os.getenv("DATABASE_URL", "sqlite:///./copilot.db")
    engine, session_factory = create_database(url)

    import app.models

    Base.metadata.create_all(bind=engine)

    settings = ai_settings if ai_settings is not None else AISettings.from_env()
    ai_service = AIService(settings=settings, llm_client=llm_client)

    app = FastAPI(
        title=SERVICE_NAME,
        version=SERVICE_VERSION,
        description=(
            "Phase 2 on-device notification ingestion, privacy-redacted cloud AI "
            "classification, AI digest summaries, reply drafting, end-of-day "
            "summaries, and voice commands with deterministic offline fallbacks."
        ),
    )
    app.state.engine = engine
    app.state.session_factory = session_factory
    app.state.ai_settings = settings
    app.state.ai_service = ai_service

    app.include_router(health.router)
    app.include_router(notifications.router)
    app.include_router(voice.router)
    app.include_router(eod.router)
    app.include_router(calls.router)

    return app
