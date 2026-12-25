# On-Device AI Voice and Notification Copilot

Phase 1 backend for an on-device notification and voice-command copilot.

It provides a FastAPI service backed by SQLite through SQLAlchemy, deterministic keyword-based notification classification, digest aggregation, and a deterministic voice-command interpreter.

## Features

- FastAPI app with SQLite persistence via SQLAlchemy 2.
- `GET /health` health check including a database connectivity probe.
- `POST /notifications/ingest` notification ingestion with classification.
- `GET /notifications/digest` aggregated notification digest with filters.
- `POST /voice/command` deterministic voice-command handling.
- Pydantic v2 request and response validation.
- Deterministic keyword classification fallback with categories and priorities.
- Pytest integration tests using FastAPI `TestClient` and `httpx`.

## Project Layout

```text
app/
  classifier.py        deterministic keyword classification
  database.py          SQLAlchemy engine/base/session factory
  deps.py              FastAPI database dependency
  factory.py           create_app application factory
  main.py              uvicorn entrypoint
  models.py            Notification and Setting models
  schemas.py           Pydantic request/response schemas
  services.py          digest and notification query helpers
  voice.py             deterministic voice command planner/executor
  routers/
    health.py
    notifications.py
    voice.py
tests/
  conftest.py
  test_async_httpx.py
  test_classifier.py
  test_health.py
  test_notifications.py
  test_voice.py
```

## Requirements

- Python 3.11+ (tested with Python 3.14)
- A virtual environment at `.venv` is already present in this workspace.

## Setup

```bash
python -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env
```

Load environment variables before starting the server:

```bash
set -a
. ./.env
set +a
```

The app defaults to `sqlite:///./copilot.db` when `DATABASE_URL` is not set.

## Run

```bash
.venv/bin/uvicorn app.main:app --host "${HOST:-127.0.0.1}" --port "${PORT:-8000}" --reload
```

Interactive OpenAPI docs are available at:

- http://127.0.0.1:8000/docs
- http://127.0.0.1:8000/openapi.json

## API

### `GET /health`

Returns service and database status.

```bash
curl http://127.0.0.1:8000/health
```

### `POST /notifications/ingest`

Ingest one notification. Classification is performed deterministically from keywords in `title`, `body`, and `app_name`.

Request body:

```json
{
  "app_name": "Bank",
  "title": "Payment failed",
  "body": "Your card was declined",
  "received_at": "2026-01-02T10:30:00Z"
}
```

`received_at` is optional and defaults to the current UTC time. Successful requests return `201` with the stored notification, its `category`, `priority`, `classification_source` (`keyword_fallback`), and `matched_keywords`.

```bash
curl -X POST http://127.0.0.1:8000/notifications/ingest \
  -H 'Content-Type: application/json' \
  -d '{"app_name":"Bank","title":"Payment failed","body":"Your card was declined"}'
```

### `GET /notifications/digest`

Returns totals, unread count, category/priority counts, and notifications ordered newest first.

Query parameters:

| Parameter | Type | Default | Description |
| --- | --- | --- | --- |
| `since` | ISO-8601 datetime | none | Include notifications received at or after this time |
| `category` | `urgent`, `finance`, `work`, `social`, `promotions`, `system`, `other` | none | Filter by category |
| `priority` | `high`, `medium`, `low` | none | Filter by priority |
| `app_name` | string (case-insensitive) | none | Filter by app name |
| `unread_only` | boolean | `false` | Include only unread notifications |
| `limit` | integer 1-200 | `50` | Maximum items returned (counts reflect all filtered rows) |

```bash
curl 'http://127.0.0.1:8000/notifications/digest?priority=high&limit=10'
```

### `POST /voice/command`

Runs a deterministic voice command against stored notifications.

Request body:

```json
{
  "text": "show urgent notifications from Bank",
  "app_name": "Bank"
}
```

Supported intents:

- `help`: `help`, `what can you do`, `commands`
- `digest`: `summarize`, `summary`, `digest`, `what did i miss`, `catch me up`, `brief`, `overview`
- `list_notifications`: `show`, `list`, `read`, `check`, `notifications`, `messages`
- `mute`: `mute`, `silence notifications`, `pause notifications`, `do not disturb`, `stop notifications`, `disable notifications`, `turn off notifications`
- `unmute`: `unmute`, `resume notifications`, `turn notifications on`, `enable notifications`, `turn on notifications`
- `unknown`: fallback when no intent matches

List and digest commands can be filtered with high-priority words (`urgent`, `high priority`, `critical`, `important`, `asap`, `emergency`), category words (`finance`, `work`, `social`, `promotions`, `system`), and `from <app>`. Use `app_name` with phrases like `from this app` to filter to the current app context.

```bash
curl -X POST http://127.0.0.1:8000/voice/command \
  -H 'Content-Type: application/json' \
  -d '{"text":"summarize my notifications"}'
```

## Classification Fallback

The classifier lowercases the notification text and scores keyword matches from `title`, `app_name` (weight 2), and `body` (weight 1). Categories are checked in this deterministic order: `urgent`, `finance`, `work`, `social`, `promotions`, `system`, with `other` as the fallback. Ties keep the earlier category.

Priority is determined deterministically:

- `high`: urgent keywords (`urgent`, `asap`, `immediately`, `emergency`, `critical`, `action required`, `deadline today`, `overdue`, `final notice`, `suspicious`, `declined`, `failed`, `fraud`, `alert`) or the `urgent` category.
- `medium`: medium keywords (`important`, `today`, `tomorrow`, `reminder`, `due`, `confirm`, `verify`, `invoice`, `meeting`, `interview`, `delivery`, `deadline`, `payment`, `appointment`) or the `finance`, `work`, and `social` categories.
- `low`: promotions/system/other categories and low-priority keywords (`sale`, `discount`, `coupon`, `promo`, `newsletter`, `offer`, `free shipping`, `limited time`, `tip`, `suggested`).

The response records `classification_source` as `keyword_fallback` and lists the matched keywords.

## Tests

```bash
.venv/bin/pytest -q
```

Tests use the `create_app` factory with an in-memory SQLite database, FastAPI `TestClient`, and an async `httpx.AsyncClient` with `ASGITransport`.

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `DATABASE_URL` | `sqlite:///./copilot.db` | SQLAlchemy database URL |
| `HOST` | `127.0.0.1` | Host used by the documented uvicorn command |
| `PORT` | `8000` | Port used by the documented uvicorn command |
