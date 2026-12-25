from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationInfo, field_validator

from app.utils import to_naive_utc, utcnow

Category = Literal[
    "urgent", "finance", "work", "social", "promotions", "system", "other"
]
Priority = Literal["high", "medium", "low"]
Intent = Literal["help", "digest", "list_notifications", "mute", "unmute", "unknown"]


class HealthResponse(BaseModel):
    status: Literal["ok"]
    service: str
    version: str
    database: Literal["ok"]
    timestamp: datetime


class NotificationCreate(BaseModel):
    app_name: str = Field(min_length=1, max_length=80)
    title: str = Field(min_length=1, max_length=200)
    body: str = Field(default="", max_length=2000)
    received_at: datetime | None = None

    @field_validator("app_name", "title", "body")
    @classmethod
    def strip_text(cls, value: str, info: ValidationInfo) -> str:
        stripped = value.strip()
        if info.field_name in ("app_name", "title") and not stripped:
            raise ValueError(f"{info.field_name} must not be blank")
        return stripped

    @field_validator("received_at")
    @classmethod
    def normalize_received_at(cls, value: datetime | None) -> datetime | None:
        if value is None:
            return None
        return to_naive_utc(value)


class NotificationOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    app_name: str
    title: str
    body: str
    category: Category
    priority: Priority
    classification_source: str
    matched_keywords: list[str] = Field(default_factory=list)
    received_at: datetime
    created_at: datetime
    is_read: bool

    @field_validator("received_at", "created_at", mode="after")
    @classmethod
    def attach_utc(cls, value: datetime) -> datetime:
        if value.tzinfo is None:
            return value.replace(tzinfo=utcnow().tzinfo)
        return value.astimezone(utcnow().tzinfo)


class DigestResponse(BaseModel):
    generated_at: datetime = Field(default_factory=utcnow)
    total: int
    unread: int
    counts_by_category: dict[str, int]
    counts_by_priority: dict[str, int]
    items: list[NotificationOut] = Field(default_factory=list)
    summary: str | None = None
    summary_source: str | None = None
    summary_used_ai: bool = False


ReplyTone = Literal["professional", "friendly", "casual", "concise"]


class ReplyDraftRequest(BaseModel):
    tone: ReplyTone = "professional"
    context: str = Field(default="", max_length=1000)
    instructions: str = Field(default="", max_length=1000)

    @field_validator("context", "instructions")
    @classmethod
    def strip_optional_text(cls, value: str) -> str:
        return value.strip()


class ReplyDraftResponse(BaseModel):
    notification_id: int
    draft: str
    source: str
    tone: ReplyTone
    used_ai: bool = False


class VoiceCommandRequest(BaseModel):
    text: str = Field(min_length=1, max_length=1000)
    app_name: str | None = Field(default=None, max_length=80)

    @field_validator("text")
    @classmethod
    def validate_text(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("text must not be blank")
        return stripped

    @field_validator("app_name")
    @classmethod
    def normalize_app_name(cls, value: str | None) -> str | None:
        if value is None:
            return None
        stripped = value.strip()
        return stripped or None


class VoiceFilter(BaseModel):
    category: Category | None = None
    priority: Priority | None = None
    app_name: str | None = None


class VoiceCommandResponse(BaseModel):
    intent: Intent
    spoken_response: str
    filters: VoiceFilter | None = None
    notifications: list[NotificationOut] = Field(default_factory=list)
    digest: DigestResponse | None = None
    muted: bool = False
    matched_keywords: list[str] = Field(default_factory=list)
