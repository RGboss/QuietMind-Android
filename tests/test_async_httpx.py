import asyncio

import httpx


def test_end_to_end_flow_with_async_httpx(app):
    async def run():
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://testserver"
        ) as client:
            health = await client.get("/health")
            assert health.status_code == 200
            assert health.json()["status"] == "ok"

            ingest = await client.post(
                "/notifications/ingest",
                json={
                    "app_name": "Calendar",
                    "title": "Project meeting today",
                    "body": "Review sprint status",
                },
            )
            assert ingest.status_code == 201
            assert ingest.json()["category"] == "work"

            digest = await client.get("/notifications/digest")
            assert digest.status_code == 200
            assert digest.json()["total"] == 1

            command = await client.post(
                "/voice/command", json={"text": "show work notifications"}
            )
            assert command.status_code == 200
            payload = command.json()
            assert payload["intent"] == "list_notifications"
            assert len(payload["notifications"]) == 1

    asyncio.run(run())
