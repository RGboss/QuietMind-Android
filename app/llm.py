from dataclasses import dataclass
from typing import Any

import httpx

from app.config import AISettings
from app.privacy import RedactionResult, redact_messages_with_report


class LLMError(RuntimeError):
    pass


@dataclass(frozen=True)
class LLMCompletion:
    content: str
    model: str
    raw: dict[str, Any]
    redaction_counts: dict[str, int]


class CloudLLMClient:
    def __init__(
        self,
        settings: AISettings,
        *,
        transport: httpx.BaseTransport | None = None,
    ) -> None:
        self.settings = settings
        self._transport = transport
        self.last_redaction_counts: dict[str, int] = {}

    @property
    def is_available(self) -> bool:
        return self.settings.is_configured

    @property
    def endpoint(self) -> str:
        base_url = self.settings.base_url.rstrip("/")
        if base_url.endswith("/chat/completions"):
            return base_url
        return f"{base_url}/chat/completions"

    def build_payload(
        self,
        messages: list[dict[str, Any]],
        *,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> tuple[dict[str, Any], RedactionResult]:
        redacted_messages, report = redact_messages_with_report(messages)
        payload: dict[str, Any] = {
            "model": self.settings.model,
            "messages": redacted_messages,
            "temperature": (
                self.settings.temperature if temperature is None else temperature
            ),
            "max_tokens": self.settings.max_tokens if max_tokens is None else max_tokens,
        }
        return payload, report

    def complete(
        self,
        messages: list[dict[str, Any]],
        *,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> LLMCompletion:
        if not self.is_available:
            raise LLMError("Cloud LLM is not configured")

        payload, report = self.build_payload(
            messages, temperature=temperature, max_tokens=max_tokens
        )
        self.last_redaction_counts = dict(report.counts)

        headers = {
            "Authorization": f"Bearer {self.settings.api_key}",
            "Content-Type": "application/json",
            "Accept": "application/json",
        }
        if self.settings.provider == "openrouter":
            headers["HTTP-Referer"] = "https://localhost"
            headers["X-Title"] = "On-Device AI Voice and Notification Copilot"

        try:
            with httpx.Client(
                timeout=self.settings.timeout_seconds, transport=self._transport
            ) as client:
                response = client.post(
                    self.endpoint, headers=headers, json=payload
                )
        except httpx.HTTPError as exc:
            raise LLMError(f"Cloud LLM request failed: {exc.__class__.__name__}") from exc

        if response.status_code >= 400:
            raise LLMError(f"Cloud LLM returned HTTP {response.status_code}")

        try:
            data = response.json()
        except ValueError as exc:
            raise LLMError("Cloud LLM returned invalid JSON") from exc

        content = self._extract_content(data)
        if not content:
            raise LLMError("Cloud LLM returned an empty response")
        model = data.get("model") if isinstance(data, dict) else None
        return LLMCompletion(
            content=content,
            model=model or self.settings.model,
            raw=data if isinstance(data, dict) else {},
            redaction_counts=dict(report.counts),
        )

    @staticmethod
    def _extract_content(data: Any) -> str:
        if not isinstance(data, dict):
            raise LLMError("Cloud LLM returned an unexpected payload")
        choices = data.get("choices")
        if not isinstance(choices, list) or not choices:
            raise LLMError("Cloud LLM response did not include choices")
        message = choices[0].get("message") if isinstance(choices[0], dict) else None
        if not isinstance(message, dict):
            raise LLMError("Cloud LLM response did not include a message")
        content = message.get("content")
        if isinstance(content, str):
            return content.strip()
        if isinstance(content, list):
            parts: list[str] = []
            for part in content:
                if isinstance(part, str):
                    parts.append(part)
                elif isinstance(part, dict) and isinstance(part.get("text"), str):
                    parts.append(part["text"])
            return "".join(parts).strip()
        return ""
