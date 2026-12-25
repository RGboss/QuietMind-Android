from datetime import datetime, timedelta, timezone


def ingest(client, **overrides):
    payload = {
        "app_name": "Mail",
        "title": "Urgent: Invoice overdue",
        "body": "Action required immediately",
    }
    payload.update(overrides)
    return client.post("/notifications/ingest", json=payload)


def test_ingest_classifies_and_returns_notification(client):
    response = ingest(
        client,
        app_name="Bank",
        title="Payment failed",
        body="Your card was declined",
        received_at="2026-01-02T10:30:00Z",
    )
    assert response.status_code == 201
    payload = response.json()
    assert payload["id"] == 1
    assert payload["app_name"] == "Bank"
    assert payload["category"] == "finance"
    assert payload["priority"] == "high"
    assert payload["classification_source"] == "keyword_fallback"
    assert set(payload["matched_keywords"]) >= {"payment", "failed", "declined"}
    assert payload["is_read"] is False
    assert payload["received_at"].startswith("2026-01-02T10:30:00")


def test_ingest_generates_received_at_when_missing(client):
    response = ingest(client, title="Hello", body="", app_name="Chat")
    assert response.status_code == 201
    payload = response.json()
    assert payload["body"] == ""
    assert payload["received_at"]
    assert payload["category"] == "other"
    assert payload["priority"] == "low"


def test_ingest_rejects_invalid_payloads(client):
    cases = [
        {"title": "Missing app"},
        {"app_name": "Mail"},
        {"app_name": "   ", "title": "Blank app"},
        {"app_name": "Mail", "title": "   "},
        {"app_name": "Mail", "title": "x" * 201},
        {"app_name": "Mail", "title": "Valid", "body": "x" * 2001},
        {"app_name": "Mail", "title": "Valid", "received_at": "not-a-date"},
        {"app_name": "Mail", "title": "Valid", "received_at": "2026-13-40T99:00:00Z"},
    ]
    for payload in cases:
        response = client.post("/notifications/ingest", json=payload)
        assert response.status_code == 422, payload


def test_digest_aggregates_and_orders_notifications(client):
    base = datetime(2026, 1, 1, 9, 0, tzinfo=timezone.utc)
    samples = [
        ("Gmail", "Team meeting today", "Project review", base),
        ("Shop", "Flash sale", "Coupon inside", base + timedelta(hours=1)),
        ("Bank", "Payment due", "Invoice reminder", base + timedelta(hours=2)),
        ("Ops", "URGENT: outage", "Action required", base + timedelta(hours=3)),
    ]
    for app_name, title, body, received_at in samples:
        response = ingest(
            client,
            app_name=app_name,
            title=title,
            body=body,
            received_at=received_at.isoformat(),
        )
        assert response.status_code == 201

    response = client.get("/notifications/digest")
    assert response.status_code == 200
    digest = response.json()

    assert digest["total"] == 4
    assert digest["unread"] == 4
    assert digest["counts_by_category"]["work"] == 1
    assert digest["counts_by_category"]["promotions"] == 1
    assert digest["counts_by_category"]["finance"] == 1
    assert digest["counts_by_category"]["urgent"] == 1
    assert digest["counts_by_category"]["other"] == 0
    assert digest["counts_by_priority"]["high"] == 1
    assert digest["counts_by_priority"]["medium"] == 2
    assert digest["counts_by_priority"]["low"] == 1
    assert [item["title"] for item in digest["items"]] == [
        "URGENT: outage",
        "Payment due",
        "Flash sale",
        "Team meeting today",
    ]


def test_digest_filters_and_limit(client):
    base = datetime(2026, 2, 1, 9, 0, tzinfo=timezone.utc)
    records = [
        ("Slack", "Urgent deadline today", "Action required", base),
        ("Slack", "Project meeting", "Weekly standup", base + timedelta(hours=1)),
        ("Bank", "Invoice due", "Payment reminder", base + timedelta(hours=2)),
        ("Bank", "Suspicious login", "Security alert", base + timedelta(days=2)),
    ]
    for app_name, title, body, received_at in records:
        assert ingest(
            client,
            app_name=app_name,
            title=title,
            body=body,
            received_at=received_at.isoformat(),
        ).status_code == 201

    by_priority = client.get("/notifications/digest", params={"priority": "high"})
    assert by_priority.status_code == 200
    payload = by_priority.json()
    assert payload["total"] == 2
    assert all(item["priority"] == "high" for item in payload["items"])

    by_category = client.get(
        "/notifications/digest", params={"category": "finance"}
    )
    assert by_category.json()["total"] == 2
    assert all(item["category"] == "finance" for item in by_category.json()["items"])

    by_app = client.get("/notifications/digest", params={"app_name": "slack"})
    assert by_app.json()["total"] == 2
    assert all(item["app_name"] == "Slack" for item in by_app.json()["items"])

    since = client.get(
        "/notifications/digest", params={"since": "2026-02-03T00:00:00Z"}
    )
    assert since.json()["total"] == 1
    assert since.json()["items"][0]["title"] == "Suspicious login"

    limited = client.get(
        "/notifications/digest", params={"limit": 2}
    )
    assert limited.status_code == 200
    assert limited.json()["total"] == 4
    assert len(limited.json()["items"]) == 2

    recent_only = client.get(
        "/notifications/digest",
        params={"since": "2026-02-02T00:00:00Z", "app_name": "Bank"},
    )
    assert recent_only.json()["total"] == 1


def test_digest_empty_database(client):
    response = client.get("/notifications/digest")
    assert response.status_code == 200
    payload = response.json()
    assert payload["total"] == 0
    assert payload["unread"] == 0
    assert payload["items"] == []
    assert payload["counts_by_category"]["urgent"] == 0
    assert payload["counts_by_priority"]["high"] == 0


def test_digest_rejects_invalid_query_parameters(client):
    assert client.get(
        "/notifications/digest", params={"category": "invalid"}
    ).status_code == 422
    assert client.get(
        "/notifications/digest", params={"priority": "critical"}
    ).status_code == 422
    assert client.get("/notifications/digest", params={"limit": 0}).status_code == 422
    assert client.get("/notifications/digest", params={"limit": 201}).status_code == 422
    assert client.get(
        "/notifications/digest", params={"since": "not-a-date"}
    ).status_code == 422
    assert client.get(
        "/notifications/digest", params={"app_name": "x" * 81}
    ).status_code == 422
