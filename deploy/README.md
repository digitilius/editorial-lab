# Deploy: local stack

[Русская версия](README.ru.md)

`compose.yaml` brings up the whole Editorial Lab stack on one machine for development: the application, its PostgreSQL 16, the `flowable-engine` service (`ghcr.io/digitilius/flowable-engine:0.2.0`, version pinned) and the engine's own PostgreSQL 17, plus **Flowset Control** (`ghcr.io/digitilius/flowset-control-community:0.1.0-flowable`, version pinned) with PostgreSQL 16 for its metadata. The application image is built from `deploy/Dockerfile`. The engine posts task webhooks to `http://app:8090/engine/webhooks` using the shared `EDITORIAL_ENGINE_WEBHOOK_SECRET` from `.env`.

## Run

Docker with Compose v2 is required. Run the commands from this directory.

The application image build resolves `jmix-sse` and `digitilius-llm-connection` from GitHub Packages and needs a token with `read:packages`. Export your GitHub user name and token in the shell (do not put them in `.env` unless you accept the risk of committing secrets by mistake):

```bash
export GPR_USER=<GitHub user name>
export GPR_TOKEN=<token with read:packages>
```

Then:

```bash
cp .env.example .env              # once; .env is not tracked by git
docker compose up -d --build --wait
```

Check it:

```bash
curl http://127.0.0.1:8090/actuator/health   # {"groups":["liveness","readiness"],"status":"UP"}
curl http://127.0.0.1:8086/actuator/health   # the engine, the same answer
curl http://127.0.0.1:8081/actuator/health    # Flowset Control (default `${FLOWSET_CONTROL_PORT:-8081}`)
```

Open the editorial app at <http://localhost:3000> and sign in as one of the first-slice seed users (`anna`, `masha`; passwords from `.env`). Use `localhost`, not `127.0.0.1`: the SPA's OAuth redirect URIs are registered for `localhost`.

The Jmix admin UI stays at <http://127.0.0.1:8090> (`admin` / `admin`, a development-only seed user).

Stop the stack with `docker compose down`; add `-v` to delete the data volumes (`app-pgdata`, `app-files`, `engine-pgdata`, `flowset-control-pgdata`).

Uploaded and generated files (import, media, export) are stored in the `app-files` Docker volume, mounted at `/app/files` in the application container.

## Services and ports

| Service | Image | Host port (default) | Variable |
| --- | --- | --- | --- |
| `web` | built from `deploy/web.Dockerfile` (nginx with the SPA) | 3000 | `EDITORIAL_WEB_PORT` |
| `app` | built from `deploy/Dockerfile` | 8090 | `EDITORIAL_APP_PORT` |
| `app-db` | `postgres:16` | 5438 | `EDITORIAL_DB_PORT` |
| `engine` | `ghcr.io/digitilius/flowable-engine:0.2.0` | 8086 | `EDITORIAL_ENGINE_PORT` |
| `engine-db` | `postgres:17` | not published | none |
| `flowset-control` | `ghcr.io/digitilius/flowset-control-community:0.1.0-flowable` | 8081 | `FLOWSET_CONTROL_PORT` |
| `flowset-control-db` | `postgres:16` | not published | none |

Every published port is bound to `127.0.0.1` only. The defaults avoid the ports that are commonly taken on developer machines (5432–5437, 8080, 8085). The `engine-db` and `flowset-control-db` databases are reachable only from the compose network. Each service has a health check, and a dependent service starts only after its database is healthy.

## Configuration

This compose stack is for **local development only**; it does **not** set `SPRING_PROFILES_ACTIVE=prod`. For non-local deployments use `SPRING_PROFILES_ACTIVE=prod` plus the required variables documented in [backend/README.md](../backend/README.md#non-local-deployment-prod-profile) (`EDITORIAL_FILES_SIGNING_SECRET`, HTTPS `EDITORIAL_SPA_REDIRECT_URIS`, `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS`).

All values come from `deploy/.env` (copy it from `.env.example`). The example contains development values only: change every password before any non-local use.

| Variable | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_WEB_PORT`, `EDITORIAL_APP_PORT`, `EDITORIAL_DB_PORT`, `EDITORIAL_ENGINE_PORT`, `FLOWSET_CONTROL_PORT` | 3000, 8090, 5438, 8086, 8081 | host ports on `127.0.0.1` only, see above; the SPA redirect URIs follow `EDITORIAL_WEB_PORT` |
| `EDITORIAL_DB_PASSWORD` | `editlab` | application database password |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | secret of the placeholder OAuth client |
| `EDITORIAL_FILES_SIGNING_SECRET` | empty (random key) | HMAC key of signed image and export URLs, at least 32 characters; without it links break on restart |
| `ENGINE_DB_PASSWORD` | `flowable` | engine database password |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / required | REST account of the application |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / required | REST account of the engine administrator |
| `ENGINE_HISTORY_LEVEL` | `audit` | Flowable history level |
| `EDITORIAL_ENGINE_WEBHOOK_SECRET` | `dev-engine-webhook-secret` | HMAC secret for `POST /engine/webhooks`; must match on `app` and `engine` |
| `FLOWSET_CONTROL_DB_PASSWORD` | `flowsetcontrol` | Flowset Control PostgreSQL password |
| `FLOWSET_CONTROL_UI_USERNAME` / `FLOWSET_CONTROL_UI_PASSWORD` | `flowset` / required | Sign-in to the Flowset Control UI |
| `EDITORIAL_SESSION_TIMEOUT` | `12h` (from app defaults) | Passed into the `app` container if set; controls AS `JSESSIONID` lifetime for SPA reload / silent authorize |

`ENGINE_APP_PASSWORD`, `ENGINE_ADMIN_PASSWORD`, and `FLOWSET_CONTROL_UI_PASSWORD` have no default: `docker compose` stops with a message if they are not set. The application reaches the engine at `http://engine:8080` with the `ENGINE_APP_USER` account, deploys the process definitions at startup and starts a process for each new article; it starts after the engine is healthy but keeps working if the engine goes down. Registering the Flowable engine inside Flowset Control uses the existing `ENGINE_ADMIN_USER` and `ENGINE_ADMIN_PASSWORD` from `.env` (see below); no extra compose variables for that link.

For Gradle builds on the host, the same token can live in `~/.gradle/gradle.properties` as `gpr.user` / `gpr.key`, or in `GITHUB_ACTOR` / `GITHUB_TOKEN`; see the root [README.md](../README.md#build-and-tests).

## LLM model connection (check blocks)

The check blocks `style.stamps` (wave 1), `requirements.coverage` and `facts.sources` (wave 2) call models through the LLM gateway ([`docs/track-4-status.md`](../docs/track-4-status.md), Part 2). Configure **at least one** active connection:

- **Platform:** Jmix admin at <http://127.0.0.1:8090> → «Подключения к моделям» (platform admin). API keys are encrypted with `EDITORIAL_LLM_ENCRYPTION_PASSWORD` (`digitilius.llm.encryption-password`); the compose stack uses the development default from `application.properties`. For non-local deployment set at least 32 characters ([`backend/README.md`](../backend/README.md#non-local-deployment-prod-profile), [`deploy/.env.example`](.env.example) comment).
- **Office BYOK:** editor via `GET/PUT /api/v1/offices/{id}/model-connection` (see Part 1 in [`docs/track-4-status.md`](../docs/track-4-status.md)).

Without a resolvable connection, LLM blocks fail with a clear block error. Wave 2 failed runs block «ready to release» until an editor override with a reason; a failed `style.stamps` block still leaves the wave 1 STYLE run done. Platform check prompts (`check.style_stamps`, `check.requirements`, `check.facts_inventory`, `check.facts_sources`) are seeded automatically on application start (`PlatformCheckPromptSeeder`); no manual prompt setup is required for the default check blocks.

## Optional WordPress 6.x (publication adapter manual test)

Profile `wordpress` adds MariaDB and WordPress 6 on **`127.0.0.1:8092`** (override with `WORDPRESS_PORT`). From `deploy/`:

```bash
docker compose --profile wordpress up -d
```

Create an Application Password in the WP admin, then add a **Publication target** in Jmix pointing at `http://127.0.0.1:8092` (use the host-mapped URL, not the Docker service name). Credentials are synthetic dev placeholders in `.env.example` only.

## Flowset Control

Flowset Control is a web console for inspecting and operating the Flowable engine. It is optional for everyday application development but completes the local operations story for Track 5.

The compose stack uses a pinned public image **`ghcr.io/digitilius/flowset-control-community:0.1.0-flowable`** (never `latest`), built from [github.com/digitilius/flowset-control-community](https://github.com/digitilius/flowset-control-community) at tag **v0.1.0-flowable**.

Open `http://127.0.0.1:<FLOWSET_CONTROL_PORT>` (default **8081**, **127.0.0.1** only). Sign in with `FLOWSET_CONTROL_UI_USERNAME` and `FLOWSET_CONTROL_UI_PASSWORD` from `.env`.

After the first login, register the engine once in the UI (not via compose environment variables):

- Engine type: **Flowable**
- Base URL (from inside the compose network): **`http://engine:8080/process-api`**
- Authentication: **HTTP Basic**
- Username and password: **`ENGINE_ADMIN_USER`** and **`ENGINE_ADMIN_PASSWORD`** from `deploy/.env` (the engine's admin REST account; history level `audit` is already set on the engine via `ENGINE_HISTORY_LEVEL`).
- Do **not** use `http://127.0.0.1:8086` here — Flowset Control calls the engine from inside Docker, not from the host browser.

Flowset's own metadata lives in the `flowset-control-pgdata` volume. The engine connection is stored in that database after UI setup and survives restarts of the `flowset-control` container; `docker compose down -v` wipes it and you must register the engine again.

The `flowset-control` service starts only after `engine` and `flowset-control-db` are healthy.

## SPA (web)

`web.Dockerfile` builds `frontend/` with Node.js 22 and serves `dist` with unprivileged nginx on port 8080 inside the container. `nginx.conf` proxies `/api`, `/oauth2` (except the SPA route `/oauth2/callback`), `/.well-known`, `/as-login` plus its stylesheets under `/aslogin/`, and signed file URLs under `/files/` to `app:8090` with the browser's `Host` header and `X-Forwarded-Proto`, so the API and the Authorization Server share the SPA origin and the core needs no CORS. The application uses `server.forward-headers-strategy=native`: an external TLS terminator must send `X-Forwarded-Proto: https` (and typically preserve `Host`) so issuer URLs, redirects and session cookies use HTTPS. Direct access to the core on `127.0.0.1:8090` still trusts forwarded headers — convenient for local Jmix admin, but do not expose that port on the public internet without a trusted proxy in front. Event streams (`/api/v1/.../events`) are not buffered. Hashed files under `/assets/` are cached for a year; `index.html` is never cached.

The composed `web` image adds browser security headers only on nginx-served SPA responses (`/`, client-side routes, `/oauth2/callback`, and `/assets/*`), not on proxied API or Authorization Server paths. The Vite dev server (`localhost:5173`) does not set these headers. Each such response includes:

- `Content-Security-Policy`: `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; font-src 'self' data:; frame-ancestors 'none'; object-src 'none'; base-uri 'self'; form-action 'self'` (`style-src 'unsafe-inline'` is required for Mantine and TipTap inline styles)
- `X-Content-Type-Options: nosniff`
- `Referrer-Policy: no-referrer`
- `X-Frame-Options: DENY`

`/as-login` and `/aslogin/` are intentionally excluded so the Authorization Server login page is not restricted by the SPA policy. Signed media under `/files/**` uses security headers from the core only (`default-src 'none'; sandbox`, plus `nosniff` and `no-referrer`). For `/files/` only, nginx access logs use a `noquery` format that records the path (`$uri`) without the query string, so HMAC parameters `exp` and `sig` do not appear in container access logs (other locations keep the default `combined` format). Rare nginx **error** log lines may still include the full request URI with query; if you terminate TLS on an external reverse proxy, apply the same path-only access-log pattern there. **HTTP Strict Transport Security** is not set on this container (plain HTTP); configure HSTS on the HTTPS-terminating reverse proxy in front of the stack.

The app's `EDITORIAL_SPA_REDIRECT_URIS` and `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS` are set in `compose.yaml` to the web port and to the Vite dev server (`http://localhost:5173`), so both work against the same stack.

Reloading the SPA clears in-memory OAuth tokens; silent re-authentication still needs a valid Authorization Server HTTP session (`JSESSIONID`, default idle timeout **12h** in `application.properties`). Override with `EDITORIAL_SESSION_TIMEOUT` on the **app** service, not `web`.

## Production deployment

The local `compose.yaml` stack is unchanged. On a server use **`compose.prod.yaml`** with pre-built images from GitHub Container Registry — no image build on the VPS.

### Prerequisites

- Docker with Compose v2.
- A small VPS is enough for a minimal install (for example **1 vCPU**, **1.5 GiB RAM**, **10 GiB** disk). **Swap is advisable** on 1.5 GiB so PostgreSQL and two JVMs do not trigger OOM kills during startup.
- If the GHCR packages are **private**, log in on the server before `pull`:

```bash
echo "<PAT with read:packages>" | docker login ghcr.io -u <GitHub user> --password-stdin
```

### Publishing images

Maintainers publish **`ghcr.io/digitilius/editorial-lab-app`** and **`ghcr.io/digitilius/editorial-lab-web`** via `.github/workflows/publish-images.yml`:

- Push a git tag `vX.Y.Z` (for example `v0.1.0`), or
- Run **workflow_dispatch** with image tag `X.Y.Z`.

Each release pushes tags **`X.Y.Z`** and **`sha-<7-char-commit>`** on both images. Version tags are **immutable** (the workflow refuses to overwrite an existing `X.Y.Z`). There is no `latest` tag. Images are **`linux/amd64` only**.

### On the server

From this directory (`deploy/`):

```bash
cp .env.prod.example .env.prod
# Edit .env.prod: set EDITORIAL_IMAGE_TAG to the published version (or sha-… for a hotfix pin).
# Generate secrets, for example:
#   openssl rand -hex 24   # database and engine passwords
#   openssl rand -hex 32   # EDITORIAL_FILES_SIGNING_SECRET, EDITORIAL_LLM_ENCRYPTION_PASSWORD
docker compose -f compose.prod.yaml --env-file .env.prod config   # fails fast if a required var is missing
docker compose -f compose.prod.yaml --env-file .env.prod pull
docker compose -f compose.prod.yaml --env-file .env.prod up -d
```

`FLOWSET_CONTROL_DB_PASSWORD` is required in `.env.prod` even when you do **not** start Flowset Control: the PostgreSQL init script creates the `flowsetcontrol` database on first boot. `FLOWSET_CONTROL_UI_PASSWORD` is only needed when you use `--profile control` (see below).

Uploaded and generated files live in the **`app-files`** volume (`EDITORIAL_FILE_STORAGE_DIR=/app/files`). PostgreSQL data is in **`pgdata`**. The init script runs **only once** on an empty `pgdata` volume; changing passwords in `.env.prod` later does not alter existing PostgreSQL roles until you change them manually or recreate the volume (data loss).

### TLS and reverse proxy

Bind the stack to **127.0.0.1** only and terminate TLS on the host (or another front proxy). Proxy **HTTPS** traffic to `127.0.0.1:${EDITORIAL_WEB_PORT}` (default **3000**). Preserve the public **`Host`** header and send **`X-Forwarded-Proto: https`** and **`X-Forwarded-For`**. The bundled `nginx.conf` passes through `X-Forwarded-Proto` from the edge when present, so OAuth redirects and `Secure` cookies work behind TLS.

For **Server-Sent Events** (`/api/v1/.../events`), disable response buffering and use a long read timeout (the in-container nginx already sets `proxy_buffering off` and `proxy_read_timeout 1h` for those paths). Allow request bodies of at least **21 MiB** on `/api/` (the SPA nginx allows up to 50 MiB).

**Caddy** example:

```caddy
editorial.example.com {
    reverse_proxy 127.0.0.1:3000 {
        header_up Host {host}
        header_up X-Forwarded-Proto {scheme}
        header_up X-Forwarded-For {remote_host}
        flush_interval -1
        transport http {
            read_timeout 1h
        }
    }
}
```

**nginx** on the host example:

```nginx
location / {
    proxy_pass http://127.0.0.1:3000;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_buffering off;
    proxy_read_timeout 1h;
    client_max_body_size 21m;
}
```

Set `EDITORIAL_SPA_REDIRECT_URIS` and `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS` in `.env.prod` to your **HTTPS** public URLs. Optionally set `EDITORIAL_FILES_PUBLIC_BASE_URL` to the same public origin.

### Jmix admin and first login

Reach the Jmix admin UI only via **SSH tunnel** or **`127.0.0.1:${EDITORIAL_APP_PORT}`** (default **8090**). Do not publish that port on `0.0.0.0`.

Liquibase creates the **`admin`** user with password **`admin`** on first database initialization (independent of `EDITORIAL_SEED_ENABLED`). `EDITORIAL_SEED_ENABLED=false` (prod default) skips demo office users only. After the first start, sign in as `admin`, **change the password immediately**, then create offices and users in the admin UI.

### Flowset Control (optional)

```bash
docker compose -f compose.prod.yaml --env-file .env.prod --profile control up -d
```

Set `FLOWSET_CONTROL_UI_PASSWORD` in `.env.prod` before enabling the profile. Open `http://127.0.0.1:<FLOWSET_CONTROL_PORT>` (default **8081**). Register the engine once in the UI:

- Engine type: **Flowable**
- Base URL: **`http://engine:8080/process-api`**
- HTTP Basic with **`ENGINE_ADMIN_USER`** / **`ENGINE_ADMIN_PASSWORD`**

See the [Flowset Control](#flowset-control) section above for the same details on the local stack.

### LLM model connection

Configure at least one active model connection in Jmix admin (platform admin). API keys are encrypted with **`EDITORIAL_LLM_ENCRYPTION_PASSWORD`** from `.env.prod` (set once per environment; rotation breaks decryption of stored keys). See [LLM model connection (check blocks)](#llm-model-connection-check-blocks).

### Upgrade

1. Set a new **`EDITORIAL_IMAGE_TAG`** in `.env.prod` (or pin **`sha-…`**).
2. `docker compose -f compose.prod.yaml --env-file .env.prod pull`
3. `docker compose -f compose.prod.yaml --env-file .env.prod up -d`

Application and engine run Liquibase on startup; PostgreSQL data and `app-files` persist across upgrades.

### Backups

Back up the PostgreSQL data and the uploaded files regularly. Prefer a logical dump, which is consistent while the stack runs: `docker compose -f compose.prod.yaml --env-file .env.prod exec -T db pg_dumpall -U postgres | gzip > backup-db.sql.gz`. For the files volume: `docker run --rm -v editorial-lab-prod_app-files:/data:ro -v "$PWD":/backup alpine tar czf /backup/app-files.tgz -C /data .`. Test restores on a non-production machine.

### Verify

```bash
curl http://127.0.0.1:3000/                              # SPA (via web)
curl http://127.0.0.1:8090/actuator/health              # core (loopback only)
```

Sign in through the public HTTPS URL with real users (not seed users unless `EDITORIAL_SEED_ENABLED=true`).
