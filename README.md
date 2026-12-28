# Digitilius Editorial Lab

[Русская версия](README.ru.md)

[![CI](https://github.com/digitilius/editorial-lab/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/digitilius/editorial-lab/actions/workflows/ci.yml)

Digitilius Editorial Lab is an editorial laboratory where people and AI agents move texts through one shared editorial process. A text is brought in by an author or an editor and goes through the steps of the process and automated checks; people make the editorial decisions, and the machine takes over routine work and points out problems.

**Status:** early development, step 1.1 (skeleton) is done. The repository contains the Jmix 3 backend skeleton with the admin UI, the Docker image of the application, a docker compose stack (the application, its database, the `flowable-engine` process service and its database) and GitHub Actions CI. Editorial features are not implemented yet; the design is in [`docs/`](docs/README.md).

## Repository layout

| Path | Contents |
| --- | --- |
| [`backend/`](backend/README.md) | Jmix 3.1.1 backend (Spring Boot, Java 21, Gradle): admin UI, Authorization Server add-on, Liquibase, Actuator |
| [`deploy/`](deploy/README.md) | [`Dockerfile`](deploy/Dockerfile) of the application image and [`compose.yaml`](deploy/compose.yaml) for the local stack |
| [`docs/`](docs/README.md) | Design documents: scope, architecture, data model, implementation plan (in Russian for now) |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml), [`.github/workflows/image.yml`](.github/workflows/image.yml) | CI workflows |
| [`LICENSE`](LICENSE) | GNU Affero General Public License v3.0 |

## Related repositories

- [digitilius/flowable-engine](https://github.com/digitilius/flowable-engine): external process engine (Apache-2.0), run from the published image `ghcr.io/digitilius/flowable-engine:0.2.0`. Local compose wires live task webhooks from the engine to the app (`ENGINE_WEBHOOK_URL` / `EDITORIAL_ENGINE_WEBHOOK_SECRET`).
- [digitilius/jmix-sse](https://github.com/digitilius/jmix-sse): live updates over SSE (used from step 1.5).
- [digitilius/digitilius-llm-connection](https://github.com/digitilius/digitilius-llm-connection): BYOK LLM connections (`online.digitilius:llm-connection-starter:0.2.1`).
- [digitilius/jmix-notify](https://github.com/digitilius/jmix-notify): notifications.
- Task board: [Digitilius Editorial Lab](https://github.com/orgs/digitilius/projects/1).

## Quick start

You need Docker with Compose v2. From a clean checkout:

```bash
cd deploy
cp .env.example .env              # once; .env is not tracked by git
docker compose up -d --build --wait
```

The copy of `.env.example` is required: `ENGINE_APP_PASSWORD` and `ENGINE_ADMIN_PASSWORD` have no default, and `docker compose` stops if they are not set.

The editorial app (SPA) is at <http://localhost:3000>; sign in as the seed users `anna` or `masha`. The first-slice check is described in [docs/step-1.8-status.md](docs/step-1.8-status.md).

Admin quick start for invites (in Russian): [docs/getting-started-admin.ru.md](docs/getting-started-admin.ru.md).

The Jmix admin UI is at <http://127.0.0.1:8090>; log in as `admin` / `admin` (a development-only seed user). Check the health endpoints:

```bash
curl http://127.0.0.1:8090/actuator/health   # {"groups":["liveness","readiness"],"status":"UP"}
curl http://127.0.0.1:8086/actuator/health   # the engine, the same answer
```

Stop the stack with `docker compose down` (add `-v` to delete the data volumes). Ports, services and details are in [deploy/README.md](deploy/README.md).

To run the backend from Gradle against a local PostgreSQL instead, see [backend/README.md](backend/README.md).

## Environment variables

All compose settings come from `deploy/.env`, which you copy from [`deploy/.env.example`](deploy/.env.example). The example contains development values only: change every password before any non-local use.

| Variable | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_APP_PORT` | 8090 | host port of the application |
| `EDITORIAL_DB_PORT` | 5438 | host port of the application database |
| `EDITORIAL_ENGINE_PORT` | 8086 | host port of the engine |
| `EDITORIAL_DB_PASSWORD` | `editlab` | application database password |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | secret of the placeholder OAuth client |
| `ENGINE_DB_PASSWORD` | `flowable` | engine database password |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / required | REST account of the application |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / required | REST account of the engine administrator |
| `ENGINE_HISTORY_LEVEL` | `audit` | Flowable history level |

Every published port is bound to `127.0.0.1` only; the engine database is not published on the host. The backend itself reads `EDITORIAL_DB_URL`, `EDITORIAL_DB_USER`, `EDITORIAL_DB_PASSWORD`, `SERVER_PORT` and `EDITORIAL_BOOTSTRAP_CLIENT_SECRET`; see [backend/README.md](backend/README.md).

## Build and tests

The backend is built with the Gradle wrapper; Java 21 is required. It depends on [`jmix-sse`](https://github.com/digitilius/jmix-sse) and [`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection) from GitHub Packages (`com.digitilius:jmix-sse-starter`, `online.digitilius:llm-connection-starter:0.2.1`). One token covers both repositories. GitHub Packages needs a token with the `read:packages` scope even for public packages. Put your GitHub user name and token in `~/.gradle/gradle.properties`:

```properties
gpr.user=<GitHub user name>
gpr.key=<token with read:packages>
```

Alternatively, export `GITHUB_ACTOR` and `GITHUB_TOKEN`. Without credentials the build stops with a short message instead of an HTTP 401.

```bash
cd backend
./gradlew build          # compile, spotlessCheck (license headers), tests
./gradlew spotlessApply  # add missing license headers
```

Tests run on in-memory HSQLDB and need no database server.

The application image is built from the repository root (BuildKit secrets for the same GitHub Packages token, not build args):

```bash
export GPR_USER=<GitHub user name>
export GPR_TOKEN=<token with read:packages>
DOCKER_BUILDKIT=1 docker build -f deploy/Dockerfile --secret id=gpr_user,env=GPR_USER --secret id=gpr_key,env=GPR_TOKEN -t editorial-lab-app .
```

For `docker compose up --build`, export the same `GPR_USER` and `GPR_TOKEN`; see [deploy/README.md](deploy/README.md).

## CI

[GitHub Actions CI](.github/workflows/ci.yml) runs on every pull request and on pushes to `main`. It builds the backend with `./gradlew build`, which includes the Spotless license header check and the tests, and lints `api/openapi.yaml` with Redocly. A separate workflow, [`image.yml`](.github/workflows/image.yml), builds the application Docker image from `deploy/Dockerfile` (without publishing it) and reports its size. It runs only when files that affect the image change: `backend/`, `deploy/`, `api/`, `LICENSE` or the workflow itself. Changes to documentation alone, such as the README or `docs/`, do not trigger it. The `frontend` job checks license headers, lints, type-checks, tests and builds the SPA in `frontend/` on Node 22, and verifies that the generated API types match `api/openapi.yaml`.

## License

Editorial Lab is licensed under the [GNU Affero General Public License v3.0 only](LICENSE) (`AGPL-3.0-only`). Copyright 2026 Stanislav Makarov and contributors.

Every source file carries a two-line license header:

```
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only
```

The header is checked by Spotless (`./gradlew build`); `./gradlew spotlessApply` adds missing headers.
