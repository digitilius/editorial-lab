# Editorial Lab backend

[Русская версия](README.ru.md)

The Jmix 3 backend of Editorial Lab (Jmix 3.1.1, Spring Boot 4.1, Java 21, Gradle 9.8, base package `com.digitilius.editoriallab`).
Step 1.1 skeleton: the Jmix admin UI, the Authorization Server add-on (placeholder client only), Russian translation, PostgreSQL through Liquibase and Spring Boot Actuator.

Dependencies on GitHub Packages: `com.digitilius:jmix-sse-starter` and `online.digitilius:llm-connection-starter:0.2.1` (same `gpr.user`/`gpr.key` as the root [README](../README.md)).

## Build and test

```bash
./gradlew build          # compile, spotlessCheck (license headers), tests
./gradlew spotlessApply  # add missing license headers
```

Tests run on in-memory HSQLDB and need no database server.
Import and export tests run the real [Pandoc](https://pandoc.org/) executable: install Pandoc 3.14 (the version pinned in `deploy/Dockerfile` and CI), for example `brew install pandoc` on macOS. Set `EDITORIAL_PANDOC_EXECUTABLE` if it is not on `PATH`.

## Run locally

To run the whole stack (application, engine and both databases) use docker compose: see [deploy/README.md](../deploy/README.md).

Start a PostgreSQL 16 database, then:

```bash
EDITORIAL_DB_URL=jdbc:postgresql://localhost:5438/editlab \
EDITORIAL_DB_USER=editlab EDITORIAL_DB_PASSWORD=editlab \
./gradlew bootRun
```

The values above are the defaults. The application listens on port 8090 (`SERVER_PORT`).
Open <http://localhost:8090> and log in as `admin` / `admin` (a development-only seed user: change it before any real deployment).
`GET /actuator/health` returns `{"status":"UP"}` without authentication.

| Variable | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_DB_URL` | `jdbc:postgresql://localhost:5438/editlab` | JDBC URL |
| `EDITORIAL_DB_USER` | `editlab` | Database user |
| `EDITORIAL_DB_PASSWORD` | `editlab` | Database password (development default) |
| `SERVER_PORT` | `8090` | HTTP port |
| `EDITORIAL_SESSION_TIMEOUT` | `12h` | Max inactive time for the Authorization Server HTTP session (`JSESSIONID`). After a SPA reload, passwordless re-entry via `/oauth2/authorize` depends on this; in-memory OAuth tokens are separate (`EDITORIAL_SPA_*_TOKEN_TTL` in `application.properties`). |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | Secret of the placeholder OAuth client, which has no roles |
| `EDITORIAL_FILES_SIGNING_SECRET` | empty (random key at startup) | HMAC key of signed file URLs (`/files/**`), at least 32 characters; **required** with `SPRING_PROFILES_ACTIVE=prod`, otherwise set outside local development or links break on restart |
| `EDITORIAL_FILES_PUBLIC_BASE_URL` | empty (base URL of the request) | Absolute base URL of the core in signed file URLs, for example behind a reverse proxy |
| `EDITORIAL_ENGINE_ENABLED` | `true` | Whether the core talks to flowable-engine; `false` runs it without processes |
| `EDITORIAL_ENGINE_URL` | `http://localhost:8086` | Base URL of flowable-engine |
| `EDITORIAL_ENGINE_USER` / `EDITORIAL_ENGINE_PASSWORD` | `app` / empty | REST account of the application in the engine (`ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` of the engine) |
| `EDITORIAL_ENGINE_WEBHOOK_SECRET` | empty (webhooks rejected) | Secret shared with the engine for webhook signatures (HMAC-SHA256) |
| `EDITORIAL_ENGINE_POLLING_ENABLED` | `true` | Reconciliation with the engine at startup and every minute |

## LLM gateway

Details and the verification command: [Track 4 status](../docs/track-4-status.md). Gateway properties in `application.properties`:

| Property | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` (`digitilius.llm.encryption-password`) | dev value | Encrypts stored API keys; at least 32 characters with `SPRING_PROFILES_ACTIVE=prod` |
| `editorial.llm.retry.backoffs` / `editorial.llm.retry.max-retry-after` | `2s,8s` / `30s` | Gateway retry delays and the `Retry-After` cap |
| `editorial.llm.stream.timeout` | `10m` | Total deadline of one stream |
| `editorial.llm.byok-failed-event.dedupe-window` | `10m` | One `byok.key.failed` event per connection per window |
| `EDITORIAL_LLM_TRACE_RETENTION` / `EDITORIAL_LLM_TRACE_CLEANUP_INTERVAL` | `14d` / `6h` | Retention and purge interval of `LlmTrace` (the journal is off unless the platform admin enables it per office) |

## Process engine

The article cycle runs as a BPMN process in [flowable-engine](https://github.com/digitilius/flowable-engine) (step 1.7). The core talks to it over REST with Basic auth and short timeouts:

- The classpath file `src/main/resources/processes/article-cycle.bpmn` (a copy of `docs/process/article-cycle.bpmn`; a test keeps them equal) is the **initial seed** (version 1 in the DB when empty). At startup, `ProcessDeployer` deploys the BPMN of `ProcessDefinition.deployedVersion` (the version deployed from the Jmix admin UI), falling back to the classpath file only when no deployed version is set; an admin-deployed version is **not** rolled back on restart. Deployment goes to every office; the office id is the engine tenant. The deployment name carries a hash of the BPMN (`article-cycle-<hash>`), so identical content is not redeployed. An office created later is deployed on its first process start.
- Creating an article starts the process `mvpArticleCycle` after the transaction commits, with the article id as business key and the variables `articleId`, `authorId` (membership id of the author) and `officeId`. When the engine is down, the article is still created without a process; it is started later.
- Engine task events arrive at `POST /engine/webhooks` (outside `/api/v1`, no user authentication). A request is accepted only with `X-Webhook-Signature: sha256=<hex>`, the HMAC-SHA256 of the raw body with `EDITORIAL_ENGINE_WEBHOOK_SECRET` (compared in constant time); otherwise 401. Each `eventId` is processed once. The body only says which process to look at: the core reads the current tasks over REST and updates the work actions (`WorkAction`), the article state (DRAFT, REVIEW, MEANING_CLOSED) and the current assignee, then publishes `action.created` / `article.changed` over SSE. When the engine cannot be read, the answer is 503 and the engine retries.
- `GET /articles/{id}/panel` and `POST /articles/{id}/actions/{action}`: the author submits the draft (`submit`; the working draft is committed as a version first when it has changes), an editor accepts (`close-meaning`) or returns (`return`) it. An editor takes the review from the pool implicitly with the first action; when another editor holds it, the answer is 409. After the engine completes the task, the core updates the state, the work actions and the panel at once. Actions outside the current step get 409; 503 when the engine is unavailable.
- `GET /actions` lists the open work actions of the current user across offices: assigned to one of the user's memberships, plus reviews waiting in the pool of offices where the user is an editor (filters `office`, `state`, `deadlineBefore`).
- Polling at startup and every minute starts the process for DRAFT articles without one (created before step 1.7 or while the engine was down) and reconciles articles whose open work actions differ from the active engine tasks, so lost webhooks are caught up.

The engine integration tests (`process/*IntegrationTest`) run the published image `ghcr.io/digitilius/flowable-engine:0.2.0` with Testcontainers on random ports; they are skipped when Docker is not available. Step 1.7.5 acceptance (`Step17AcceptanceIntegrationTest`) forwards live engine webhooks through a host relay to the app and only runs in CI with Docker. Compose sets `EDITORIAL_ENGINE_WEBHOOK_SECRET` on the app and the same value as `ENGINE_WEBHOOK_SECRET` on the engine.

## Import and export

The core converts documents with [Pandoc](https://pandoc.org/) (see "Build and test" for the version). Operations:

- `POST /imports` converts a docx synchronously; `POST /articles` with `source: upload` and `importId` then creates the article. Images (png, jpeg, gif, webp, up to 10 MB) are kept as article media.
- `POST /articles` with `textFormat: markdown` parses pasted markdown; without the field the text stays plain.
- `POST /versions/{id}/exports` builds docx or markdown (a zip with `media/` when the text has images) and returns a signed download URL.
- Images and export files are served at `/files/**` by HMAC-signed URLs without a Bearer token (15 minutes by default); set `EDITORIAL_FILES_SIGNING_SECRET` outside local development. When `EDITORIAL_FILES_PUBLIC_BASE_URL` is empty, URLs use the current request host (same-origin proxy via nginx or Vite). Behind a TLS terminator the proxy must send `X-Forwarded-Proto: https` (`server.forward-headers-strategy=native`); session cookies are `HttpOnly` and `SameSite=Lax`, with `Secure` when the request is HTTPS. The Authorization Server servlet session idle limit defaults to **12h** (`EDITORIAL_SESSION_TIMEOUT`), not Spring Boot’s implicit 30m — separate from the **15m** access token.

A db-scheduler job periodically deletes unused imports (`article` unset) older than the retention period, removing their source docx and staged media files from `ContentStorage`. Imports already linked to an article are kept with their files.

## Non-local deployment (`prod` profile)

Local `./gradlew bootRun` and the compose stack intentionally keep development defaults (pre-filled `admin` login, optional signing secret, localhost OAuth redirect URIs). For any non-local deployment, activate the opt-in `prod` profile:

```bash
export SPRING_PROFILES_ACTIVE=prod
```

Required environment variables (startup fails with a clear message if they are missing or invalid):

| Variable | Requirement |
| --- | --- |
| `EDITORIAL_FILES_SIGNING_SECRET` | At least 32 characters |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` | At least 32 characters (BYOK API key encryption; see `ProdDeploymentRequirements`) |
| `EDITORIAL_SPA_REDIRECT_URIS` | HTTPS SPA callback URL(s), comma-separated if several |
| `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS` | HTTPS post-logout URL(s) |

Optional: `EDITORIAL_SEED_ENABLED=true` only when the first-slice demo office and users are intended (default with `prod` is off). The Jmix login form is not pre-filled when `prod` is active.

See also [deploy/README.md](../deploy/README.md) (compose remains a local stack and does not enable `prod`).

| Variable / property | Default | Purpose |
| --- | --- | --- |
| `editorial.imports.unused-retention` / `EDITORIAL_IMPORTS_UNUSED_RETENTION` | `7d` | Delete unused imports older than this |
| `editorial.imports.cleanup-interval` / `EDITORIAL_IMPORTS_CLEANUP_INTERVAL` | `6h` | How often the unused-import cleanup job runs |

The acceptance tests use the synthetic fixture in `src/test/resources/fixtures` (see its README); real documents are never committed. Design: [import-export.md](../docs/architecture/import-export.md) (Russian).
