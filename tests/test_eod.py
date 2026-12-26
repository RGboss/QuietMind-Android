from datetime import datetime, timedelta, timezone

from fastapi.testclient import TestClient

from app.ai import AI_SOURCE, FALLBACK_SOURCE
from app.config import AISettings
from app.factory import create_app
from app.privacy import REDACTED_CARD, REDACTED_OTP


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
        return response


def _prompt_text(call):
    content = call["messages"][-1]["content"]
    return content if isinstance(content, str) else str(content)


def _ingest(client, **overrides):
    payload = {
        "app_name": "Bank",
        "title": "Payment failed",
        "body": "Your card was declined",
        "received_at": datetime.now(timezone.utc).isoformat(),
    }
    payload.update(overrides)
    response = client.post("/notifications/ingest", json=payload)
    assert response.status_code == 201
    return response.json()


def test_eod_summary_empty_day_falls_back_cleanly(client):
    response = client.get("/eod/summary")
    assert response.status_code == 200
    payload = response.json()
    assert payload["eod_summary"]["total_notifications"] == 0
    assert payload["eod_summary"]["call_logs_count"] == 0
    assert payload["eod_summary"]["used_ai"] is False
    assert payload["summary_source"] == FALLBACK_SOURCE
    assert payload["next_steps"] == []
    assert payload["date"]


def test_eod_summary_uses_todays_notifications_and_prioritizes_next_steps(client):
    _ingest(
        client,
        app_name="Ops",
        title="URGENT outage still active",
        body="Action required immediately",
    )
    _ingest(
        client,
        app_name="Slack",
        title="Project review tomorrow",
        body="Please confirm the meeting",
    )
    old = (datetime.now(timezone.utc) - timedelta(days=3)).isoformat()
    _ingest(client, app_name="Old", title="Old alert", body="ignored", received_at=old)

    response = client.post(
        "/eod/summary",
        json={
            "call_logs": [
                {
                    "contact_name": "Alex",
                    "phone_number": "+1 555 123 4567",
                    "direction": "missed",
                    "duration_seconds": 0,
                },
                "Outgoing call to Mom",
            ]
        },
    )
    assert response.status_code == 200
    payload = response.json()
    summary = payload["eod_summary"]
    assert summary["total_notifications"] == 2
    assert summary["unread"] == 2
    assert summary["high_priority"] == 1
    assert summary["call_logs_count"] == 2
    assert summary["used_ai"] is False
    assert payload["summary_source"] == FALLBACK_SOURCE
    assert "2 notification(s)" in summary["summary"]
    assert "2 call log(s)" in summary["summary"]
    assert "1 missed" in summary["summary"]
    combined_logs = " ".join(summary["call_logs"])
    assert "555" not in combined_logs
    assert "Alex" in combined_logs

    priorities = [step["priority"] for step in payload["next_steps"]]
    assert priorities[0] == "high"
    assert priorities == sorted(
        priorities, key=lambda value: {"high": 0, "medium": 1, "low": 2}[value]
    )
    actions = " ".join(step["action"] for step in payload["next_steps"])
    assert "Return missed call to Alex" in actions
    assert "URGENT outage still active" in actions


def test_eod_summary_get_accepts_call_logs_query_list(client):
    _ingest(client, title="Payment failed", body="Action required immediately")
    response = client.get(
        "/eod/summary",
        params=[
            ("call_logs", "Missed call from +1 555 123 4567"),
            ("call_logs", "Incoming call with Jordan"),
        ],
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["eod_summary"]["call_logs_count"] == 2
    assert "555" not in " ".join(payload["eod_summary"]["call_logs"])
    assert "Return missed call" in payload["next_steps"][0]["action"]


def test_eod_summary_ai_prompt_and_output_are_redacted():
    fake = FakeLLM(
        [
            '{"category":"finance","priority":"high","matched_keywords":["card"]}',
            '{"summary":"AI end of day summary for OTP 482913.",'
            '"next_steps":[{"priority":"high","action":"Call Alex back about card 4111 1111 1111 1111"},'
            '{"priority":"medium","action":"Review invoice email"}]}',
        ]
    )
    settings = AISettings(api_key="free-key", model="free-test-model")
    app = create_app("sqlite://", ai_settings=settings, llm_client=fake)
    with TestClient(app) as client:
        _ingest(
            client,
            app_name="Bank",
            title="Payment failed OTP 482913",
            body="Card 4111 1111 1111 1111 declined",
        )
        response = client.post(
            "/eod/summary",
            json={
                "call_logs": [
                    {
                        "contact_name": "Alex",
                        "phone_number": "+1 555 123 4567",
                        "direction": "missed",
                    }
                ]
            },
        )
        assert response.status_code == 200
        payload = response.json()
        assert payload["eod_summary"]["source"] == AI_SOURCE
        assert payload["eod_summary"]["used_ai"] is True
        assert payload["used_ai"] is True
        assert payload["summary_source"] == AI_SOURCE
        assert "482913" not in payload["eod_summary"]["summary"]
        assert REDACTED_OTP in payload["eod_summary"]["summary"]
        first_step = payload["next_steps"][0]
        assert first_step["priority"] == "high"
        assert "4111" not in first_step["action"]
        assert REDACTED_CARD in first_step["action"]

    assert len(fake.calls) == 2
    prompt = _prompt_text(fake.calls[1])
    for secret in ("482913", "4111 1111 1111 1111", "555 123 4567"):
        assert secret not in prompt
    assert REDACTED_OTP in prompt
    assert REDACTED_CARD in prompt
    assert "[REDACTED_PHONE]" in prompt


def test_eod_summary_ai_failure_uses_deterministic_fallback():
    fake = FakeLLM(
        [
            '{"category":"finance","priority":"high","matched_keywords":["payment"]}',
            RuntimeError("offline"),
        ]
    )
    app = create_app(
        "sqlite://",
        ai_settings=AISettings(api_key="free-key", model="free-test-model"),
        llm_client=fake,
    )
    with TestClient(app) as client:
        _ingest(client, app_name="Bank", title="Payment failed", body="Declined")
        response = client.post("/eod/summary", json={"call_logs": []})
        assert response.status_code == 200
        payload = response.json()
        assert payload["summary_source"] == FALLBACK_SOURCE
        assert payload["eod_summary"]["used_ai"] is False
        assert payload["next_steps"]
        assert payload["next_steps"][0]["priority"] == "high"


def test_eod_summary_accepts_bare_call_log_list_body(client):
    response = client.post(
        "/eod/summary", json=["Missed call from Sam", "Outgoing call to Pat"]
    )
    assert response.status_code == 200
    assert response.json()["eod_summary"]["call_logs_count"] == 2
