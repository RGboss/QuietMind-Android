import json

import httpx
import pytest

from app.config import AISettings
from app.llm import CloudLLMClient, LLMError
from app.privacy import (
    REDACTED_BANK_ACCOUNT,
    REDACTED_CARD,
    REDACTED_CVV,
    REDACTED_OTP,
    REDACTED_TOKEN,
)


def make_settings(**overrides):
    values = {
        "provider": "openrouter",
        "api_key": "test-key",
        "base_url": "https://llm.example.com/v1",
        "model": "free-test-model",
        "timeout_seconds": 5,
        "max_tokens": 256,
        "temperature": 0.2,
        "enabled": True,
    }
    values.update(overrides)
    return AISettings(**values)


def test_client_redacts_every_message_before_http_request():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["headers"] = dict(request.headers)
        captured["body"] = json.loads(request.content)
        return httpx.Response(
            200,
            json={
                "model": "free-test-model",
                "choices": [{"message": {"content": "classify-ok"}}],
            },
        )

    client = CloudLLMClient(
        make_settings(), transport=httpx.MockTransport(handler)
    )
    completion = client.complete(
        [
            {
                "role": "system",
                "content": "Never reveal OTP 482913 or card 4111 1111 1111 1111",
            },
            {
                "role": "user",
                "content": (
                    "CVV 123 Account number: 1234567890 "
                    "Bearer super-secret-bearer-token"
                ),
            },
        ]
    )

    assert completion.content == "classify-ok"
    assert completion.model == "free-test-model"
    assert captured["url"] == "https://llm.example.com/v1/chat/completions"
    assert captured["headers"]["authorization"] == "Bearer test-key"
    assert captured["body"]["model"] == "free-test-model"
    assert captured["body"]["max_tokens"] == 256
    assert captured["body"]["temperature"] == 0.2

    serialized = json.dumps(captured["body"])
    for secret in (
        "482913",
        "4111 1111 1111 1111",
        "CVV 123",
        "1234567890",
        "super-secret-bearer-token",
    ):
        assert secret not in serialized
    combined = " ".join(
        message["content"] for message in captured["body"]["messages"]
    )
    for marker in (
        REDACTED_OTP,
        REDACTED_CARD,
        REDACTED_CVV,
        REDACTED_BANK_ACCOUNT,
        REDACTED_TOKEN,
    ):
        assert marker in combined
    assert completion.redaction_counts["otp"] == 1
    assert completion.redaction_counts["card"] == 1
    assert completion.redaction_counts["cvv"] == 1
    assert completion.redaction_counts["bank_account"] == 1
    assert completion.redaction_counts["token"] == 1
    assert client.last_redaction_counts == completion.redaction_counts


def test_client_custom_generation_options_and_endpoint_suffix():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["body"] = json.loads(request.content)
        return httpx.Response(
            200,
            json={"choices": [{"message": {"content": [{"type": "text", "text": "ok"}]}}]},
        )

    client = CloudLLMClient(
        make_settings(base_url="https://llm.example.com/v1/chat/completions"),
        transport=httpx.MockTransport(handler),
    )
    completion = client.complete(
        [{"role": "user", "content": "hello"}], temperature=0.7, max_tokens=42
    )
    assert completion.content == "ok"
    assert captured["url"] == "https://llm.example.com/v1/chat/completions"
    assert captured["body"]["temperature"] == 0.7
    assert captured["body"]["max_tokens"] == 42


def test_build_payload_redacts_without_mutating_messages():
    messages = [{"role": "user", "content": "OTP is 482913"}]
    client = CloudLLMClient(make_settings())
    payload, report = client.build_payload(messages)
    assert "482913" not in payload["messages"][0]["content"]
    assert REDACTED_OTP in payload["messages"][0]["content"]
    assert messages[0]["content"] == "OTP is 482913"
    assert report.counts == {"otp": 1}


def test_unconfigured_client_does_not_send_request():
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request)
        return httpx.Response(500)

    client = CloudLLMClient(
        make_settings(api_key=None), transport=httpx.MockTransport(handler)
    )
    assert client.is_available is False
    with pytest.raises(LLMError, match="not configured"):
        client.complete([{"role": "user", "content": "hi"}])
    assert calls == []


@pytest.mark.parametrize(
    ("response", "message"),
    [
        (httpx.Response(500, json={"error": "bad"}), "HTTP 500"),
        (httpx.Response(401, text="unauthorized"), "HTTP 401"),
        (httpx.Response(200, text="not json"), "invalid JSON"),
        (httpx.Response(200, json={"choices": []}), "choices"),
        (httpx.Response(200, json={"choices": [{}]}), "message"),
        (
            httpx.Response(200, json={"choices": [{"message": {"content": ""}}]}),
            "empty",
        ),
    ],
)
def test_client_raises_llm_error_for_bad_responses(response, message):
    client = CloudLLMClient(
        make_settings(), transport=httpx.MockTransport(lambda _: response)
    )
    with pytest.raises(LLMError, match=message):
        client.complete([{"role": "user", "content": "hi"}])


def test_client_wraps_network_errors():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("connection refused", request=request)

    client = CloudLLMClient(
        make_settings(), transport=httpx.MockTransport(handler)
    )
    with pytest.raises(LLMError, match="ConnectError"):
        client.complete([{"role": "user", "content": "hi"}])
