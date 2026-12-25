import os
from collections.abc import Mapping
from typing import Any
from urllib.parse import urlsplit

from pydantic import BaseModel, ConfigDict, Field, field_validator


PROVIDER_DEFAULTS: dict[str, tuple[str, str]] = {
    "openrouter": (
        "https://openrouter.ai/api/v1",
        "meta-llama/llama-3.3-70b-instruct:free",
    ),
    "groq": (
        "https://api.groq.com/openai/v1",
        "llama-3.3-70b-versatile",
    ),
    "gemini": (
        "https://generativelanguage.googleapis.com/v1beta/openai",
        "gemini-2.0-flash",
    ),
    "openai-compatible": (
        "https://openrouter.ai/api/v1",
        "meta-llama/llama-3.3-70b-instruct:free",
    ),
}

PROVIDER_KEY_ALIASES: dict[str, tuple[str, ...]] = {
    "openrouter": ("OPENROUTER_API_KEY",),
    "groq": ("GROQ_API_KEY",),
    "gemini": ("GEMINI_API_KEY",),
}


class AISettings(BaseModel):
    model_config = ConfigDict(extra="ignore", frozen=True, str_strip_whitespace=True)

    provider: str = Field(default="openrouter", min_length=1, max_length=64)
    api_key: str | None = Field(default=None, max_length=4096)
    base_url: str = Field(default="https://openrouter.ai/api/v1", min_length=1, max_length=2048)
    model: str = Field(
        default="meta-llama/llama-3.3-70b-instruct:free",
        min_length=1,
        max_length=200,
    )
    timeout_seconds: float = Field(default=20.0, gt=0, le=120)
    max_tokens: int = Field(default=512, ge=1, le=8192)
    temperature: float = Field(default=0.2, ge=0, le=2)
    enabled: bool = True

    @field_validator("api_key", mode="before")
    @classmethod
    def normalize_api_key(cls, value: Any) -> Any:
        if value is None:
            return None
        if not isinstance(value, str):
            return value
        stripped = value.strip()
        return stripped or None

    @field_validator("provider", "model", mode="before")
    @classmethod
    def normalize_lowercase_text(cls, value: Any) -> Any:
        if isinstance(value, str):
            return value.strip()
        return value

    @field_validator("base_url")
    @classmethod
    def validate_base_url(cls, value: str) -> str:
        parsed = urlsplit(value)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError("base_url must be an http(s) URL with a host")
        return value.rstrip("/")

    @property
    def is_configured(self) -> bool:
        return self.enabled and bool(self.api_key)

    @classmethod
    def from_env(cls, environ: Mapping[str, str] | None = None) -> "AISettings":
        env = os.environ if environ is None else environ
        provider = (
            env.get("LLM_PROVIDER")
            or env.get("AI_PROVIDER")
            or ""
        ).strip().lower()

        if not provider:
            for candidate in ("openrouter", "groq", "gemini"):
                if any(env.get(alias) for alias in PROVIDER_KEY_ALIASES[candidate]):
                    provider = candidate
                    break
        if not provider:
            provider = "openrouter"
        if provider not in PROVIDER_DEFAULTS and "custom" not in provider:
            default_url, default_model = PROVIDER_DEFAULTS["openrouter"]
        else:
            default_url, default_model = PROVIDER_DEFAULTS.get(
                provider, PROVIDER_DEFAULTS["openrouter"]
            )

        api_key = (
            env.get("LLM_API_KEY")
            or env.get("AI_API_KEY")
            or next(
                (
                    env.get(alias)
                    for alias in PROVIDER_KEY_ALIASES.get(provider, ())
                    if env.get(alias)
                ),
                None,
            )
        )
        base_url = (
            env.get("LLM_BASE_URL")
            or env.get("LLM_API_URL")
            or env.get("AI_BASE_URL")
            or default_url
        )
        model = env.get("LLM_MODEL") or env.get("AI_MODEL") or default_model

        values: dict[str, Any] = {
            "provider": provider,
            "api_key": api_key,
            "base_url": base_url,
            "model": model,
        }
        for field_name, env_name, alias in (
            ("timeout_seconds", "LLM_TIMEOUT_SECONDS", "AI_TIMEOUT_SECONDS"),
            ("max_tokens", "LLM_MAX_TOKENS", "AI_MAX_TOKENS"),
            ("temperature", "LLM_TEMPERATURE", "AI_TEMPERATURE"),
            ("enabled", "LLM_ENABLED", "AI_ENABLED"),
        ):
            raw = env.get(env_name)
            if raw is None:
                raw = env.get(alias)
            if raw is not None and raw.strip() != "":
                values[field_name] = raw

        return cls.model_validate(values)


def load_ai_settings() -> AISettings:
    return AISettings.from_env()
