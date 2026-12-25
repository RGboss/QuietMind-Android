from datetime import datetime, timezone
import json

from fastapi.testclient import TestClient
import httpx
import pytest

from app.ai import (
    AI_SOURCE,
    FALLBACK_SOURCE,
    AIService,
    classify_notification_with_ai,
    draft_reply,
    summarize_digest,
)
from app.config import AISettings
from app.factory import create_app
from app.llm import CloudLLMClient, LLMCompletion
from app.privacy import (
    REDACTED_BANK_ACCOUNT,
    REDACTED_CARD,
    REDACTED_CVV,
    REDACTED_OTP,
    REDACTED_TOKEN,
)
from app.schemas import DigestResponse, NotificationOut


class FakeLLM:
    def __init__(self, responses=None, *, is_available=True):
        self.responses = list(responses or [])
        self.is_available = is_available
        self.calls = []

    def complete(self, messages, *, temperature=None, max_tokens=None):
        self.calls.append(
            {
                "messages": [dict(message) for message in messages],
                "temperature": temperature,
                "max_tokens": max_tokens,
            }
        )
        response = self.responses.pop(0)
        if isinstance(response, BaseException):
            raise response
        if isinstance(response, dict):
            return response
        return LLMCompletion(
            content=response,
            model="fake-model",
            raw={},
            redaction_counts={},
        )


def _prompt_text(call):
    return " ".join(message["content"] for message in call["messages"])


def make_notification_out(**overrides):
    values = {
        "id": 1,
        "app_name": "Bank",
        "title": "Payment failed",
        "body": "Your card was declined",
        "category": "finance",
        "priority": "high",
        "classification_source": "keyword_fallback",
        "matched_keywords": ["payment", "failed", "declined"],
        "received_at": datetime(2026, 1, 2, 10, 30, tzinfo=timezone.utc),
        "created_at": datetime(2026, 1, 2, 10, 30, tzinfo=timezone.utc),
        "is_read": False,
    }
    values.update(overrides)
    return NotificationOut(**values)


def make_digest(items=None):
    items = items if items is not None else [make_notification_out()]
    counts_by_category = {
        "urgent": 0,
        "finance": 0,
        "work": 0,
        "social": 0,
        "promotions": 0,
        "system": 0,
        "other": 0,
    }
    counts_by_priority = {"high": 0, "medium": 0, "low": 0}
    unread = 0
    for item in items:
        counts_by_category[item.category] += 1
        counts_by_priority[item.priority] += 1
        if not item.is_read:
            unread += 1
    return DigestResponse(
        total=len(items),
        unread=unread,
        counts_by_category=counts_by_category,
        counts_by_priority=counts_by_priority,
        items=items,
    )


def test_ai_classification_success_redacts_input_and_uses_json():
    fake = FakeLLM(
        [
            "```json\n"
            '{"category":"finance","priority":"high",'
            '"matched_keywords":["Payment","CARD"]}\n```'
        ]
    )
    service = AIService(llm_client=fake)
    result = classify_notification_with_ai(
        title="Payment failed for card 4111 1111 1111 1111",
        body="OTP 482913 and account number: 1234567890",
        app_name="Bank",
        ai_service=service,
    )
    assert result.category == "finance"
    assert result.priority == "high"
    assert result.matched_keywords == ["payment", "card"]
    assert result.source == AI_SOURCE
    prompt = _prompt_text(fake.calls[0])
    for secret in ("4111 1111 1111 1111", "482913", "1234567890"):
        assert secret not in prompt
    assert REDACTED_CARD in prompt
    assert REDACTED_OTP in prompt
    assert REDACTED_BANK_ACCOUNT in prompt


def test_ai_classification_invalid_priority_uses_fallback_priority():
    fake = FakeLLM(
        ['{"category":"work","priority":"extreme","matched_keywords":[]}']
    )
    result = classify_notification_with_ai(
        title="Hello there", app_name="Chat", ai_service=AIService(llm_client=fake)
    )
    assert result.category == "work"
    assert result.priority == "low"
    assert result.source == AI_SOURCE


@pytest.mark.parametrize(
    "response",
    [
        "not json at all",
        '{"category":"invalid","priority":"high"}',
        RuntimeError("boom"),
        "",
    ],
)
def test_ai_classification_falls_back_on_bad_or_failed_response(response):
    fake = FakeLLM([response])
    result = classify_notification_with_ai(
        title="Payment failed",
        body="Your card was declined",
        app_name="Bank",
        ai_service=AIService(llm_client=fake),
    )
    assert result.category == "finance"
    assert result.priority == "high"
    assert result.source == "keyword_fallback"


def test_ai_classification_uses_fallback_when_unavailable():
    fake = FakeLLM([], is_available=False)
    result = classify_notification_with_ai(
        title="URGENT outage",
        app_name="Ops",
        ai_service=AIService(llm_client=fake),
    )
    assert result.category == "urgent"
    assert result.source == "keyword_fallback"
    assert fake.calls == []


def test_offline_digest_summary_is_deterministic_and_redacts_titles():
    digest = make_digest(
        [
            make_notification_out(
                title="Invoice OTP 482913 card 4111 1111 1111 1111",
                category="finance",
                priority="high",
            ),
            make_notification_out(
                id=2,
                title="Team meeting",
                category="work",
                priority="medium",
                is_read=True,
            ),
        ]
    )
    result = summarize_digest(digest)
    assert result.source == FALLBACK_SOURCE
    assert "2 notification(s)" in result.summary
    assert "1 high priority" in result.summary
    assert "1 unread" in result.summary
    for secret in ("482913", "4111 1111 1111 1111"):
        assert secret not in result.summary
    assert REDACTED_OTP in result.summary
    assert REDACTED_CARD in result.summary


def test_offline_digest_summary_empty():
    result = summarize_digest(make_digest([]))
    assert result.source == FALLBACK_SOURCE
    assert result.summary == "No notifications to summarize."


def test_ai_digest_summary_redacts_prompt_and_falls_back_on_error():
    digest = make_digest(
        [
            make_notification_out(
                title="Payment failed",
                body="OTP 482913 CVV 123",
            )
        ]
    )
    fake = FakeLLM(["AI summary text."])
    result = summarize_digest(digest, AIService(llm_client=fake))
    assert result.source == AI_SOURCE
    assert result.summary == "AI summary text."
    prompt = _prompt_text(fake.calls[0])
    assert "482913" not in prompt
    assert "CVV 123" not in prompt
    assert REDACTED_OTP in prompt
    assert REDACTED_CVV in prompt

    failing = FakeLLM([RuntimeError("offline")])
    fallback = summarize_digest(digest, AIService(llm_client=failing))
    assert fallback.source == FALLBACK_SOURCE
    assert "1 notification(s)" in fallback.summary


def test_reply_draft_offline_is_context_aware_and_redacted():
    result = draft_reply(
        title="Payment failed OTP 482913",
        body="Card 4111 1111 1111 1111 was declined",
        app_name="Bank",
        category="finance",
        priority="high",
        context="I already paid with account number: 1234567890",
        tone="concise",
    )
    assert result.source == FALLBACK_SOURCE
    assert result.tone == "concise"
    assert "Payment failed" in result.draft
    assert "Regarding" in result.draft
    assert "already paid" in result.draft
    for secret in (
        "482913",
        "4111 1111 1111 1111",
        "1234567890",
    ):
        assert secret not in result.draft
    assert REDACTED_OTP in result.draft
    assert REDACTED_BANK_ACCOUNT in result.draft


def test_ai_reply_draft_redacts_prompt_and_output():
    fake = FakeLLM(["Thanks, I will handle CVV 9876 and call you back."])
    result = draft_reply(
        title="Payment failed",
        body="Bank account number: 1234567890 password=hunter2",
        app_name="Bank",
        category="finance",
        priority="high",
        context="My card 4111 1111 1111 1111 was used",
        tone="friendly",
        instructions="Keep it short; token=topsecret123",
        ai_service=AIService(llm_client=fake),
    )
    assert result.source == AI_SOURCE
    assert result.tone == "friendly"
    assert "9876" not in result.draft
    assert REDACTED_CVV in result.draft
    prompt = _prompt_text(fake.calls[0])
    for secret in (
        "1234567890",
        "hunter2",
        "4111 1111 1111 1111",
        "topsecret123",
    ):
        assert secret not in prompt
    for marker in (REDACTED_BANK_ACCOUNT, REDACTED_CARD, REDACTED_TOKEN):
        assert marker in prompt


def test_ai_reply_draft_falls_back_on_error():
    fake = FakeLLM([RuntimeError("down")])
    result = draft_reply(
        title="Team meeting",
        app_name="Slack",
        category="work",
        priority="medium",
        context="Tomorrow at 10",
        ai_service=AIService(llm_client=fake),
    )
    assert result.source == FALLBACK_SOURCE
    assert "Team meeting" in result.draft
    assert "Tomorrow at 10" in result.draft


def test_offline_endpoints_digest_summary_and_reply_draft(client):
    ingest = client.post(
        "/notifications/ingest",
        json={
            "app_name": "Bank",
            "title": "Payment failed OTP 482913",
            "body": "Card 4111 1111 1111 1111 declined",
        },
    )
    assert ingest.status_code == 201
    notification_id = ingest.json()["id"]

    digest = client.get("/notifications/digest")
    assert digest.status_code == 200
    payload = digest.json()
    assert payload["summary"]
    assert payload["summary_source"] == FALLBACK_SOURCE
    assert payload["summary_used_ai"] is False
    assert "482913" not in payload["summary"]

    reply = client.post(
        f"/notifications/{notification_id}/reply-draft",
        json={"tone": "friendly", "context": "I will call the bank today"},
    )
    assert reply.status_code == 200
    reply_payload = reply.json()
    assert reply_payload["notification_id"] == notification_id
    assert reply_payload["source"] == FALLBACK_SOURCE
    assert reply_payload["tone"] == "friendly"
    assert reply_payload["used_ai"] is False
    assert "482913" not in reply_payload["draft"]
    assert "I will call the bank today" in reply_payload["draft"]

    empty_body = client.post(f"/notifications/{notification_id}/reply-draft")
    assert empty_body.status_code == 200
    assert empty_body.json()["tone"] == "professional"


def test_reply_draft_endpoint_errors_and_validation(client):
    missing = client.post("/notifications/999/reply-draft", json={})
    assert missing.status_code == 404

    ingest = client.post(
        "/notifications/ingest",
        json={"app_name": "Mail", "title": "Hello"},
    )
    notification_id = ingest.json()["id"]
    assert (
        client.post(
            f"/notifications/{notification_id}/reply-draft", json={"tone": "angry"}
        ).status_code
        == 422
    )
    assert (
        client.post(
            f"/notifications/{notification_id}/reply-draft",
            json={"context": "x" * 1001},
        ).status_code
        == 422
    )


def test_mocked_ai_end_to_end_endpoints_never_send_raw_secrets():
    fake = FakeLLM(
        [
            '{"category":"finance","priority":"high","matched_keywords":["card"]}',
            "AI digest summary.",
            "AI reply draft.",
        ]
    )
    settings = AISettings(api_key="test-key", model="fake-model")
    app = create_app("sqlite://", ai_settings=settings, llm_client=fake)
    with TestClient(app) as client:
        ingest = client.post(
            "/notifications/ingest",
            json={
                "app_name": "Bank",
                "title": "Payment failed",
                "body": (
                    "OTP 482913 card 4111 1111 1111 1111 CVV 123 "
                    "account number: 1234567890 Bearer abcdefghijklmnop123456"
                ),
            },
        )
        assert ingest.status_code == 201
        notification = ingest.json()
        assert notification["classification_source"] == AI_SOURCE
        assert notification["category"] == "finance"
        assert notification["priority"] == "high"

        digest = client.get("/notifications/digest")
        assert digest.status_code == 200
        digest_payload = digest.json()
        assert digest_payload["summary"] == "AI digest summary."
        assert digest_payload["summary_source"] == AI_SOURCE
        assert digest_payload["summary_used_ai"] is True

        reply = client.post(
            f"/notifications/{notification['id']}/reply-draft",
            json={
                "tone": "casual",
                "context": "My CVV 321 should not leak",
                "instructions": "password=hunter2",
            },
        )
        assert reply.status_code == 200
        reply_payload = reply.json()
        assert reply_payload["draft"] == "AI reply draft."
        assert reply_payload["source"] == AI_SOURCE
        assert reply_payload["used_ai"] is True

    assert len(fake.calls) == 3
    all_prompts = "\n".join(_prompt_text(call) for call in fake.calls)
    for secret in (
        "482913",
        "4111 1111 1111 1111",
        "CVV 123",
        "1234567890",
        "abcdefghijklmnop123456",
        "CVV 321",
        "hunter2",
    ):
        assert secret not in all_prompts
    for marker in (
        REDACTED_OTP,
        REDACTED_CARD,
        REDACTED_CVV,
        REDACTED_BANK_ACCOUNT,
        REDACTED_TOKEN,
    ):
        assert marker in all_prompts


def test_real_client_with_mock_transport_redacts_all_cloud_requests():
    captured = []

    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content)
        captured.append(body)
        if len(captured) == 1:
            content = json.dumps(
                {
                    "category": "finance",
                    "priority": "high",
                    "matched_keywords": ["payment"],
                }
            )
        elif len(captured) == 2:
            content = "Redacted cloud digest summary."
        else:
            content = "Cloud drafted reply."
        return httpx.Response(
            200,
            json={"model": "free-test-model", "choices": [{"message": {"content": content}}]},
        )

    settings = AISettings(
        api_key="free-key",
        base_url="https://llm.example.com/v1",
        model="free-test-model",
    )
    llm_client = CloudLLMClient(
        settings, transport=httpx.MockTransport(handler)
    )
    app = create_app("sqlite://", ai_settings=settings, llm_client=llm_client)

    with TestClient(app) as client:
        ingest = client.post(
            "/notifications/ingest",
            json={
                "app_name": "Bank",
                "title": "Payment failed",
                "body": (
                    "OTP 482913 card 4111 1111 1111 1111 CVV 123 "
                    "account number: 1234567890 token=topsecret123"
                ),
            },
        )
        assert ingest.status_code == 201
        assert ingest.json()["classification_source"] == AI_SOURCE

        digest = client.get("/notifications/digest")
        assert digest.status_code == 200
        assert digest.json()["summary"] == "Redacted cloud digest summary."

        notification_id = ingest.json()["id"]
        reply = client.post(
            f"/notifications/{notification_id}/reply-draft",
            json={
                "context": "Call me about card 4111 1111 1111 1111",
                "instructions": "Use Bearer abcdefghijklmnop123456",
            },
        )
        assert reply.status_code == 200
        assert reply.json()["draft"] == "Cloud drafted reply."

    assert len(captured) == 3
    serialized = "\n".join(json.dumps(body) for body in captured)
    for secret in (
        "482913",
        "4111 1111 1111 1111",
        "CVV 123",
        "1234567890",
        "topsecret123",
        "abcdefghijklmnop123456",
    ):
        assert secret not in serialized
    for marker in (
        REDACTED_OTP,
        REDACTED_CARD,
        REDACTED_CVV,
        REDACTED_BANK_ACCOUNT,
        REDACTED_TOKEN,
    ):
        assert marker in serialized
    assert all("free-key" not in json.dumps(body) for body in captured)
