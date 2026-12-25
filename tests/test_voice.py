def ingest(client, app_name, title, body, received_at=None):
    payload = {"app_name": app_name, "title": title, "body": body}
    if received_at is not None:
        payload["received_at"] = received_at
    response = client.post("/notifications/ingest", json=payload)
    assert response.status_code == 201
    return response.json()


def test_help_intent(client):
    response = client.post("/voice/command", json={"text": "help"})
    assert response.status_code == 200
    payload = response.json()
    assert payload["intent"] == "help"
    assert "summarize" in payload["spoken_response"]
    assert payload["muted"] is False
    assert payload["notifications"] == []
    assert payload["digest"] is None


def test_digest_intent_returns_summary(client):
    ingest(client, "Bank", "Payment failed", "Card declined")
    ingest(client, "Shop", "Flash sale", "Big discount")
    ingest(client, "Chat", "Hello", "Just saying hi")

    response = client.post(
        "/voice/command", json={"text": "Summarize my notifications"}
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["intent"] == "digest"
    assert payload["digest"]["total"] == 3
    assert payload["digest"]["unread"] == 3
    assert "3 notification(s)" in payload["spoken_response"]
    assert "1 high priority" in payload["spoken_response"]


def test_list_urgent_notifications(client):
    ingest(client, "Ops", "URGENT: outage", "Action required")
    ingest(client, "Shop", "Flash sale", "Discount")
    ingest(client, "Bank", "Payment failed", "Declined")

    response = client.post(
        "/voice/command", json={"text": "Show urgent notifications"}
    )
    payload = response.json()
    assert payload["intent"] == "list_notifications"
    assert payload["filters"]["priority"] == "high"
    assert payload["filters"]["category"] is None
    assert {item["title"] for item in payload["notifications"]} == {
        "URGENT: outage",
        "Payment failed",
    }
    assert "Found 2 matching notification(s)" in payload["spoken_response"]


def test_list_by_category(client):
    ingest(client, "Bank", "Invoice due", "Payment reminder")
    ingest(client, "Chat", "Hello", "Just saying hi")

    response = client.post(
        "/voice/command", json={"text": "read finance notifications"}
    )
    payload = response.json()
    assert payload["intent"] == "list_notifications"
    assert payload["filters"]["category"] == "finance"
    assert [item["title"] for item in payload["notifications"]] == ["Invoice due"]


def test_list_from_app_is_case_insensitive(client):
    ingest(client, "Slack", "Project meeting", "Standup")
    ingest(client, "Gmail", "Invoice due", "Payment")

    response = client.post(
        "/voice/command", json={"text": "read notifications from Slack"}
    )
    payload = response.json()
    assert payload["intent"] == "list_notifications"
    assert payload["filters"]["app_name"] == "slack"
    assert len(payload["notifications"]) == 1
    assert payload["notifications"][0]["app_name"] == "Slack"


def test_list_from_context_app(client):
    ingest(client, "Slack", "Project meeting", "Standup")
    ingest(client, "Gmail", "Invoice due", "Payment")

    response = client.post(
        "/voice/command",
        json={"text": "show notifications from this app", "app_name": "Slack"},
    )
    payload = response.json()
    assert payload["filters"]["app_name"] == "Slack"
    assert len(payload["notifications"]) == 1
    assert payload["notifications"][0]["app_name"] == "Slack"


def test_list_no_matches(client):
    response = client.post(
        "/voice/command", json={"text": "show urgent notifications"}
    )
    payload = response.json()
    assert payload["intent"] == "list_notifications"
    assert payload["notifications"] == []
    assert payload["spoken_response"] == "No matching notifications."


def test_mute_and_unmute_persist_state(client):
    muted = client.post(
        "/voice/command", json={"text": "mute notifications"}
    )
    assert muted.status_code == 200
    assert muted.json()["intent"] == "mute"
    assert muted.json()["muted"] is True
    assert muted.json()["spoken_response"] == "Notifications muted."

    help_response = client.post("/voice/command", json={"text": "help"})
    assert help_response.json()["muted"] is True

    unmuted = client.post(
        "/voice/command", json={"text": "unmute notifications"}
    )
    assert unmuted.status_code == 200
    assert unmuted.json()["intent"] == "unmute"
    assert unmuted.json()["muted"] is False


def test_unknown_intent(client):
    response = client.post(
        "/voice/command", json={"text": "order me a pizza"}
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["intent"] == "unknown"
    assert "help" in payload["spoken_response"]
    assert payload["filters"] is None


def test_voice_command_validation(client):
    assert client.post("/voice/command", json={}).status_code == 422
    assert (
        client.post("/voice/command", json={"text": ""}).status_code == 422
    )
    assert (
        client.post("/voice/command", json={"text": "   "}).status_code == 422
    )
    assert (
        client.post("/voice/command", json={"text": "x" * 1001}).status_code == 422
    )
    assert (
        client.post(
            "/voice/command", json={"text": "help", "app_name": "x" * 81}
        ).status_code
        == 422
    )
