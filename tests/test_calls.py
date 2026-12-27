def screen(client, **payload):
    return client.post("/calls/screen", json=payload)


def test_screen_normal_caller_is_allowed(client):
    response = screen(
        client,
        caller_number="+15551234567",
        caller_name="Alice Johnson",
        reason="Calling about our appointment",
    )
    assert response.status_code == 200
    body = response.json()
    assert body["screening_action"] == "allow"
    assert body["risk_level"] == "low"
    assert body["suggested_reply"]


def test_screen_spam_caller_is_rejected(client):
    response = screen(
        client,
        caller_number="+18005550199",
        caller_name="Spam Risk",
        reason="Suspected spam caller",
    )
    assert response.status_code == 200
    body = response.json()
    assert body["screening_action"] == "reject"
    assert body["risk_level"] == "high"
    assert body["suggested_reply"]


def test_screen_unknown_or_private_caller_is_silenced(client):
    for caller_number, caller_name in (
        ("+15550000000", "Unknown"),
        ("", "Private Caller"),
        ("Private", "Private Caller"),
    ):
        response = screen(
            client,
            caller_number=caller_number or "Private",
            caller_name=caller_name,
        )
        assert response.status_code == 200
        body = response.json()
        assert "screening_action" in body
    response = screen(
        client,
        caller_number="+15550100",
        caller_name="Unknown",
        reason="No caller ID",
    )
    assert response.status_code == 200
    body = response.json()
    assert body["screening_action"] == "silence"
    assert body["risk_level"] == "medium"
    assert body["suggested_reply"]


def test_screen_expected_delivery_is_allowed(client):
    response = screen(
        client,
        caller_number="+15550100",
        caller_name="Unknown",
        reason="I am expecting a delivery call",
    )
    assert response.status_code == 200
    body = response.json()
    assert body["screening_action"] == "allow"
    assert body["risk_level"] == "low"


def test_screen_rejects_invalid_payloads(client):
    cases = [
        {},
        {"caller_number": "+15551234567"},
        {"caller_name": "Alice"},
        {"caller_number": "   ", "caller_name": "Alice"},
        {"caller_number": "+15551234567", "caller_name": "   "},
        {"caller_number": "x" * 41, "caller_name": "Alice"},
        {"caller_number": "+15551234567", "caller_name": "x" * 121},
        {"caller_number": "+15551234567", "caller_name": "Alice", "reason": "x" * 501},
    ]
    for payload in cases:
        response = client.post("/calls/screen", json=payload)
        assert response.status_code == 422, payload
