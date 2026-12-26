# On-Device AI Voice and Notification Copilot

An Android notification and voice-command copilot with a FastAPI backend. Notifications are captured on the device, classified deterministically offline, optionally summarized/drafted with a cloud LLM after regex redaction, and queried through deterministic voice commands.

## Architecture

```mermaid
flowchart LR
    subgraph Android["Android app (Kotlin, Jetpack Compose)"]
        NLS["CopilotNotificationListenerService"]
        PREFS["SettingsRepository (DataStore)"]
        ROOM[("Room / local SQLite")]
        REPO["NotificationRepository"]
        VM["CopilotViewModel"]
        RETRO["Retrofit + OkHttp"]

        NLS --> REPO
        PREFS --> REPO
        REPO --> ROOM
        VM --> REPO
        REPO --> RETRO
    end

    subgraph Backend["FastAPI backend (Python)"]
        API["health / notifications / voice routers"]
        CLASS["Deterministic classifier"]
        PRIV["Privacy redaction layer"]
        AI["AIService (AI with deterministic fallback)"]
        DB[("SQLite via SQLAlchemy")]

        API --> CLASS
        API --> AI
        API --> DB
        CLASS --> DB
        AI --> PRIV
    end

    LLM["Cloud LLM provider (optional)"]

    RETRO -->|"HTTP JSON (when not local-only)"| API
    PRIV -->|"redacted prompts only"| LLM
    REPO -.->|"local-only / offline mode"| ROOM
```

Key properties:

- **Offline first.** The Android app stores captured notifications in Room and falls back to local classification, local digests, local voice commands, and local reply templates when the backend is unavailable.
- **Backend optional AI.** AI features require an API key in the backend environment. Without one, or on any LLM error/invalid output, deterministic keyword classification, template summaries, and template reply drafts are used.
- **Privacy enforced before egress.** Sensitive values are redacted in the backend before any cloud LLM call. The Android app also offers local-only mode and app allow/block lists.
- **Deterministic voice control.** Voice commands are parsed by keyword rules in both the backend and the Android offline fallback; no cloud speech or LLM call is required for command routing.

## Features

- FastAPI service with SQLite persistence through SQLAlchemy 2 and Pydantic v2 validation.
- `GET /health` health check with a database connectivity probe.
- `POST /notifications/ingest` notification ingestion with AI classification when configured, otherwise deterministic keyword classification.
- `GET /notifications/digest` aggregated digest with filters, optional AI summary, and deterministic fallback summary.
- `POST /notifications/{id}/reply-draft` context-aware reply drafting with tone and optional AI, redacted prompts, and deterministic fallback templates.
- `POST /voice/command` deterministic voice intent planning, filtering, digest/list execution, and mute/unmute settings.
- Android notification listener, Room persistence, DataStore settings, allow/block lists, local-only mode, offline upload queue with retry, Retrofit backend client, speech recognizer, Compose dashboard/digest/settings UI, and reply draft sheet.
- Pytest integration/unit tests using FastAPI `TestClient` and async `httpx.AsyncClient`.

## Project Layout

```text
app/
  ai.py                AI classification, digest summaries, reply drafts + fallbacks
  classifier.py        deterministic keyword classification
  config.py            AI provider/environment settings
  database.py          SQLAlchemy engine/base/session factory
  deps.py              FastAPI database and AI dependencies
  factory.py           create_app application factory
  llm.py               OpenAI-compatible cloud LLM client with redaction
  main.py              uvicorn entrypoint
  models.py            Notification and Setting models
  privacy.py           regex redaction rules and placeholders
  schemas.py           Pydantic request/response schemas
  services.py          digest and notification query helpers
  utils.py             UTC helpers
  voice.py             deterministic voice command planner/executor
  routers/
    health.py
    notifications.py
    voice.py
android-app/
  app/src/main/java/com/aivoice/copilot/
    data/local/        Room entities, DAO, database, local classifier
    data/prefs/        DataStore settings repository
    data/remote/       Retrofit API, DTOs, URL normalization
    data/repository/   sync queue, local/remote digest, voice, drafts
    notifications/     NotificationListenerService and access helpers
    ui/                ViewModel, Compose screens, components, theme
    voice/             Android speech recognizer wrapper
  app/src/main/res/xml/network_security_config.xml
  app/build.gradle.kts
.github/workflows/ci.yml
tests/
  conftest.py
  test_ai_config.py
  test_ai_features.py
  test_async_httpx.py
  test_classifier.py
  test_health.py
  test_llm_client.py
  test_notifications.py
  test_privacy.py
  test_voice.py
```

## Requirements

- Backend: Python 3.11+ (currently tested with Python 3.14).
- Android build: JDK 17+, Android SDK Platform 34, Android Build Tools, and Gradle 8.9+ (or Android Studio with a compatible bundled Gradle).

## Backend Setup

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

### Run

```bash
.venv/bin/uvicorn app.main:app --host "${HOST:-127.0.0.1}" --port "${PORT:-8000}" --reload
```

Interactive OpenAPI docs are available at:

- http://127.0.0.1:8000/docs
- http://127.0.0.1:8000/openapi.json

To connect the Android app using its default backend URL (`http://127.0.0.1:8004`), run the backend on port `8004` and listen on all interfaces when using a physical device:

```bash
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8004
```

## API Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/health` | Service and database status |
| `POST` | `/notifications/ingest` | Ingest and classify one notification |
| `GET` | `/notifications/digest` | Filtered digest, counts, and summary |
| `POST` | `/notifications/{notification_id}/reply-draft` | Generate a reply draft for a notification |
| `POST` | `/voice/command` | Plan and execute a deterministic voice command |

Hidden compatibility aliases for reply drafting also exist at `/notifications/{notification_id}/draft-reply` and `/notifications/{notification_id}/reply` (omitted from the OpenAPI schema).

### `GET /health`

Returns service name, version, timestamp, and database status.

```bash
curl http://127.0.0.1:8000/health
```

### `POST /notifications/ingest`

Ingest one notification. Classification is performed by the configured AI model when available, otherwise deterministically from keywords in `title`, `body`, and `app_name`.

Request body:

```json
{
  "app_name": "Bank",
  "title": "Payment failed",
  "body": "Your card was declined",
  "received_at": "2026-01-02T10:30:00Z"
}
```

`received_at` is optional and defaults to the current UTC time. Successful requests return `201` with the stored notification, its `category`, `priority`, `classification_source` (`ai` or `keyword_fallback`), and `matched_keywords`.

```bash
curl -X POST http://127.0.0.1:8000/notifications/ingest \
  -H 'Content-Type: application/json' \
  -d '{"app_name":"Bank","title":"Payment failed","body":"Your card was declined"}'
```

### `GET /notifications/digest`

Returns totals, unread count, category/priority counts, notifications ordered newest first, and a summary with `summary`, `summary_source` (`ai` or `deterministic_fallback`), and `summary_used_ai`.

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

### `POST /notifications/{notification_id}/reply-draft`

Generates a reply draft for a stored notification. Returns `404` when the notification does not exist.

Request body (all fields optional):

```json
{
  "tone": "professional",
  "context": "I am traveling until Friday",
  "instructions": "Ask for the invoice as a PDF"
}
```

Supported `tone` values: `professional`, `friendly`, `casual`, `concise`. The response includes `notification_id`, `draft`, `source` (`ai` or `deterministic_fallback`), `tone`, and `used_ai`.

```bash
curl -X POST http://127.0.0.1:8000/notifications/1/reply-draft \
  -H 'Content-Type: application/json' \
  -d '{"tone":"friendly","context":"I am traveling until Friday"}'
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

- `help`: `help`, `what can you do`, `commands`, `how does this work`
- `digest`: `summarize`, `summarise`, `summary`, `digest`, `what did i miss`, `catch me up`, `brief`, `overview`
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

## Android APK Build and Setup

The Android app is in `android-app/` and uses Jetpack Compose, Room, DataStore, Retrofit/OkHttp, Kotlin Coroutines, and the Android `NotificationListenerService`.

Build configuration:

- Application ID: `com.aivoice.copilot`
- `compileSdk` / `targetSdk`: 34
- `minSdk`: 26
- Version: `0.3.0`
- Android Gradle Plugin: 8.7.3
- Kotlin: 2.0.21
- Gradle wrapper properties target: 8.9

### Build the debug APK

1. Install JDK 17+, Android SDK Platform 34, and Android Build Tools.
2. Point `ANDROID_HOME` (or `local.properties`) at your Android SDK.
3. Build with Gradle 8.9+ or Android Studio.

Command line (Gradle 8.9+ installed and `ANDROID_HOME` set):

```bash
cd android-app
gradle assembleDebug
```

If you prefer the Gradle wrapper and have Gradle 8.9 available, generate it once and then use it:

```bash
cd android-app
gradle wrapper --gradle-version 8.9
./gradlew assembleDebug
```

Android Studio alternative: open the `android-app/` directory and run **Build > Build APK(s)**.

The debug APK is written to:

```text
android-app/app/build/outputs/apk/debug/app-debug.apk
```

Install it on a device or emulator:

```bash
adb install -r android-app/app/build/outputs/apk/debug/app-debug.apk
```

### Connect the app to the backend

Start the backend first (see [Run](#run)). Then in the Android app open **Settings > Backend**:

| Device type | Backend base URL to use |
| --- | --- |
| Android emulator | `http://10.0.2.2:8004` (or `http://10.0.2.2:8000` if the backend runs on port 8000) |
| Physical device on the same LAN | `http://<host-lan-ip>:8004` (run uvicorn with `--host 0.0.0.0`) |
| Physical device with USB port forwarding | `http://127.0.0.1:8004` after `adb reverse tcp:8004 tcp:8004` |
| App default | `http://127.0.0.1:8004` |

Tap **Save URL**, then **Test** to check `GET /health`. The app permits cleartext HTTP only to support local development; use HTTPS for production deployments.

### Grant permissions and configure privacy

1. Open the app and grant **Notification access** from the prompt or **Settings > Notification access**. Enable **AI Voice Copilot Notification Access** in system settings.
2. Grant the microphone permission when you first use a voice command.
3. In **Settings > Privacy**:
   - **Local-only mode**: keeps notifications in Room, disables backend uploads, remote digests, and remote reply drafting.
   - **Auto-sync captured notifications**: uploads newly captured items immediately when local-only mode is off.
   - **Pause notification capture**: temporarily ignores incoming notifications.
   - **App allowlist / blocklist**: comma- or newline-separated app names or package names; matching is case-insensitive and the blocklist takes precedence. An empty allowlist allows all apps.
4. **Settings > Offline queue** shows pending uploads and enables **Retry pending uploads**. Failed uploads stay queued for retry.
5. Use the **Dashboard** for captured notifications, voice commands, health/sync status, and opening reply draft sheets. Use **Digest** for filtered summaries and AI/local digests.

The app manifest sets `android:allowBackup="false"` so notification data is not included in Android cloud backups.

## Classification and AI Fallbacks

The deterministic classifier lowercases the notification text and scores keyword matches from `title`, `app_name` (weight 2), and `body` (weight 1). Categories are checked in this deterministic order: `urgent`, `finance`, `work`, `social`, `promotions`, `system`, with `other` as the fallback. Ties keep the earlier category.

Priority is determined deterministically:

- `high`: urgent keywords (`urgent`, `asap`, `immediately`, `emergency`, `critical`, `action required`, `deadline today`, `overdue`, `final notice`, `suspicious`, `declined`, `failed`, `fraud`, `alert`) or the `urgent` category.
- `medium`: medium keywords (`important`, `today`, `tomorrow`, `reminder`, `due`, `confirm`, `verify`, `invoice`, `meeting`, `interview`, `delivery`, `deadline`, `payment`, `appointment`) or the `finance`, `work`, and `social` categories.
- `low`: promotions/system/other categories and low-priority keywords (`sale`, `discount`, `coupon`, `promo`, `newsletter`, `offer`, `free shipping`, `limited time`, `tip`, `suggested`).

When AI is configured:

- **Ingest classification** asks the model for strict JSON with `category`, `priority`, and `matched_keywords`. Invalid JSON, unknown categories, or request errors fall back to the deterministic classifier.
- **Digest summaries** send redacted counts and up to 15 redacted notification previews. Errors, empty responses, or unavailable AI fall back to a deterministic summary.
- **Reply drafts** send redacted notification fields, tone, context, and instructions. Generated drafts are redacted before return; failures fall back to deterministic templates.

## Privacy and Redaction Design

Redaction is implemented in `app/privacy.py` and applied before any notification content leaves the backend in a cloud LLM request.

| Sensitive data | Placeholder | Examples matched |
| --- | --- | --- |
| One-time codes | `[REDACTED_OTP]` | OTP, verification/login/2FA/passcode labels, 4-8 digit codes |
| Payment cards | `[REDACTED_CARD]` | 13-19 digit card numbers with optional spaces or hyphens |
| Card security codes | `[REDACTED_CVV]` | CVV/CVC/CSC labels with 3-4 digits |
| Bank accounts | `[REDACTED_BANK_ACCOUNT]` | Account/acct labels, 6-18 digit accounts, IBAN-like values |
| Tokens, keys, passwords | `[REDACTED_TOKEN]` | Secret/password/token assignments, Bearer/Basic credentials, JWTs, PEM private keys, API-key formats (`sk_`, `pk_`, `rk_`, GitHub, Slack, AWS, Google), sensitive query parameters, long random tokens |

Design details:

- **Pre-egress redaction.** `CloudLLMClient.build_payload()` redacts every message before building the request payload, and AI helpers redact fields before assembling prompts. Sensitive query parameters and PEM key blocks are removed; labeled secrets, cards, OTPs, CVVs, and accounts are replaced with placeholders.
- **Redacted output.** Reply drafts and digest fallback text are passed through the redactor before being returned or stored.
- **Redaction reporting.** The redactor returns per-kind counts (`RedactionResult.counts`); the LLM client records the last counts in `last_redaction_counts`, and `LLMCompletion.redaction_counts` reports counts for each completion. Raw secrets are never logged.
- **No hardcoded secrets.** API keys come only from environment variables on the backend. `.env` files, SQLite databases, APKs, build outputs, and logs are excluded by `.gitignore`. The Android client contains no LLM API key.
- **Local control on-device.** Android allow/block lists are applied before a notification is stored or uploaded. Local-only mode prevents any notification upload and keeps digests, voice commands, classification, and reply templates on-device.
- **Backup exclusion.** `android:allowBackup="false"` keeps app notification storage out of Android backups.
- **Transport note.** `android-app/app/src/main/res/xml/network_security_config.xml` permits cleartext traffic for local development. Restrict or remove this and use HTTPS/TLS before production use.

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `DATABASE_URL` | `sqlite:///./copilot.db` | SQLAlchemy database URL |
| `HOST` | `127.0.0.1` | Host used by the documented uvicorn command |
| `PORT` | `8000` | Port used by the documented uvicorn command |
| `LLM_PROVIDER` / `AI_PROVIDER` | inferred from keys, else `openrouter` | `openrouter`, `groq`, `gemini`, or a custom OpenAI-compatible provider name |
| `LLM_API_KEY` / `AI_API_KEY` | unset | Primary LLM API key; provider aliases also work |
| `OPENROUTER_API_KEY`, `GROQ_API_KEY`, `GEMINI_API_KEY` | unset | Provider-specific key aliases |
| `LLM_BASE_URL` / `AI_BASE_URL` | provider default | OpenAI-compatible base URL |
| `LLM_MODEL` / `AI_MODEL` | provider default | Model name, e.g. `meta-llama/llama-3.3-70b-instruct:free` |
| `LLM_TIMEOUT_SECONDS` / `AI_TIMEOUT_SECONDS` | `20` | Request timeout |
| `LLM_MAX_TOKENS` / `AI_MAX_TOKENS` | `512` | Maximum completion tokens |
| `LLM_TEMPERATURE` / `AI_TEMPERATURE` | `0.2` | Sampling temperature |
| `LLM_ENABLED` / `AI_ENABLED` | `true` | Set to `false` to disable cloud AI |

Provider defaults:

| Provider | Base URL | Default model |
| --- | --- | --- |
| `openrouter` | `https://openrouter.ai/api/v1` | `meta-llama/llama-3.3-70b-instruct:free` |
| `groq` | `https://api.groq.com/openai/v1` | `llama-3.3-70b-versatile` |
| `gemini` | `https://generativelanguage.googleapis.com/v1beta/openai` | `gemini-2.0-flash` |

## Tests

Run the backend test suite:

```bash
PYTHONPATH=. .venv/bin/pytest -q
```

Latest local result:

```text
126 passed, 1 warning in 7.24s
```

The single warning is a FastAPI/Starlette deprecation notice about `httpx` usage in `TestClient`.

| Test module | Tests |
| --- | --- |
| `test_ai_config.py` | 20 |
| `test_ai_features.py` | 17 |
| `test_async_httpx.py` | 1 |
| `test_classifier.py` | 11 |
| `test_health.py` | 2 |
| `test_llm_client.py` | 11 |
| `test_notifications.py` | 7 |
| `test_privacy.py` | 47 |
| `test_voice.py` | 10 |
| **Total** | **126** |

Tests use the `create_app` factory with an in-memory SQLite database, FastAPI `TestClient`, and an async `httpx.AsyncClient` with `ASGITransport`. Privacy tests verify redaction rules and ensure sensitive values are not sent in LLM payloads; AI tests verify fallback behavior and provider configuration.

CI runs the same pytest suite on pushes and pull requests through `.github/workflows/ci.yml`.

## License

MIT. See [LICENSE](LICENSE).
