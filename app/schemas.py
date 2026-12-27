from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationInfo, field_validator

from app.utils import to_naive_utc, utcnow

Category = Literal[
    "urgent", "finance", "work", "social", "promotions", "system", "other"
]
Priority = Literal["high", "medium", "low"]
Intent = Literal["help", "digest", "list_notifications", "mute", "unmute", "unknown"]
ScreeningAction = Literal["allow", "silence", "reject"]
RiskLevel = Literal["low", "medium", "high"]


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


class CallLogEntry(BaseModel):
    model_config = ConfigDict(extra="allow")

    contact_name: str | None = Field(default=None, max_length=120)
    name: str | None = Field(default=None, max_length=120)
    phone_number: str | None = Field(default=None, max_length=40)
    number: str | None = Field(default=None, max_length=40)
    direction: str | None = Field(default=None, max_length=32)
    call_type: str | None = Field(default=None, max_length=32)
    type: str | None = Field(default=None, max_length=32)
    duration_seconds: int | None = Field(default=None, ge=0)
    duration: int | None = Field(default=None, ge=0)
    timestamp: str | datetime | None = None


CallLogItem = str | CallLogEntry


class EodSummaryRequest(BaseModel):
    call_logs: list[CallLogItem] = Field(default_factory=list, max_length=200)

    @field_validator("call_logs")
    @classmethod
    def validate_call_logs(cls, value: list[CallLogItem]) -> list[CallLogItem]:
        for item in value:
            if isinstance(item, str) and len(item) > 500:
                raise ValueError("call_logs entries must be at most 500 characters")
        return value


class NextStep(BaseModel):
    priority: Priority = "medium"
    title: str = ""
    action: str
    reason: str = ""
    category: str | None = None
    source: str = "notification"
    notification_id: int | None = None


class EodSummary(BaseModel):
    summary: str
    text: str = ""
    source: str = "deterministic_fallback"
    used_ai: bool = False
    date: str
    total_notifications: int = 0
    total: int = 0
    unread: int = 0
    high_priority: int = 0
    counts_by_category: dict[str, int] = Field(default_factory=dict)
    counts_by_priority: dict[str, int] = Field(default_factory=dict)
    call_logs_count: int = 0
    call_log_count: int = 0
    call_logs: list[str] = Field(default_factory=list)
    highlights: list[str] = Field(default_factory=list)


class EodSummaryResponse(BaseModel):
    generated_at: datetime = Field(default_factory=utcnow)
    date: str
    eod_summary: EodSummary
    next_steps: list[NextStep] = Field(default_factory=list)
    summary_source: str = "deterministic_fallback"
    used_ai: bool = False


class CallScreenRequest(BaseModel):
    caller_number: str = Field(min_length=1, max_length=40)
    caller_name: str = Field(min_length=1, max_length=120)
    reason: str | None = Field(default=None, max_length=500)

    @field_validator("caller_number", "caller_name")
    @classmethod
    def strip_required_text(cls, value: str, info: ValidationInfo) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError(f"{info.field_name} must not be blank")
        return stripped

    @field_validator("reason")
    @classmethod
    def strip_reason(cls, value: str | None) -> str | None:
        if value is None:
            return None
        stripped = value.strip()
        return stripped or None


class CallScreenResponse(BaseModel):
    screening_action: ScreeningAction
    risk_level: RiskLevel
    suggested_reply: str
