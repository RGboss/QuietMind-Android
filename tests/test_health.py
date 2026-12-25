from datetime import datetime


def test_health_ok(client):
    response = client.get("/health")
    assert response.status_code == 200
    payload = response.json()
    assert payload["status"] == "ok"
    assert payload["database"] == "ok"
    assert payload["service"] == "On-Device AI Voice and Notification Copilot"
    assert payload["version"] == "0.1.0"
    assert datetime.fromisoformat(payload["timestamp"].replace("Z", "+00:00"))


def test_openapi_docs_available(client):
    response = client.get("/openapi.json")
    assert response.status_code == 200
    paths = response.json()["paths"]
    assert "/health" in paths
    assert "/notifications/ingest" in paths
    assert "/notifications/digest" in paths
    assert "/voice/command" in paths
