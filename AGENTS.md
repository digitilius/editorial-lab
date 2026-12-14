# AGENTS.md

Instructions for coding agents working in this repository. The design and the binding rules live in
[`docs/`](docs/README.md); this file only summarizes them. Read the linked source before acting.

## Sources of truth

- Agent rules: [`docs/implementation-plan.md` §6](docs/implementation-plan.md#6-правила-для-агента).
- Decisions: the «Решения» log in [`docs/README.md`](docs/README.md#решения), read bottom-up; the latest entry wins.
- Open questions: [`docs/questions.md`](docs/questions.md).
- Entities and enums: [`docs/model/entities.md`](docs/model/entities.md).
- Contracts: machine-readable [`api/openapi.yaml`](api/openapi.yaml) and [`api/document.schema.json`](api/document.schema.json); prose specs in [`docs/architecture/contracts/`](docs/architecture/contracts/) (`openapi.md`, `document-schema.md`, `anchor.md`, `check-block.md`, `llm-gateway.md`).
- Recommended reading order: [`docs/implementation-plan.md` §3](docs/implementation-plan.md#3-порядок-чтения-для-агента).

## Repository layout and builds

- `backend/` — Jmix 3.1.1 backend on Spring Boot 4, Java 21, Gradle wrapper.
- `deploy/` — application `Dockerfile` and `compose.yaml` for the local stack.
- `docs/` — product and architecture design (in Russian for now).
- `.github/workflows/` — `ci.yml` (backend build and tests) and `image.yml` (Docker image).
- `api/` — `openapi.yaml` and `document.schema.json`; `frontend/` is the React + TypeScript SPA (see its README).

Build and test the backend:

```bash
cd backend
./gradlew build          # compile, Spotless check, tests
./gradlew spotlessApply  # add missing license headers
```

Build and test the frontend (Node 22):

```bash
cd frontend
npm ci
npm run check:headers && npm run lint && npm run typecheck && npm test && npm run build
npm run generate:api     # regenerate src/api/schema.d.ts after api/openapi.yaml changes
```

Tests use in-memory HSQLDB, so no database server is needed. The local stack (`cd deploy && cp .env.example .env && docker compose up -d --build --wait`) serves the app at <http://127.0.0.1:8090>.

## Rules

1. License header: every Java and Gradle file starts with the two-line header `// Copyright 2026 Stanislav Makarov and contributors` / `// SPDX-License-Identifier: AGPL-3.0-only`; Spotless enforces it ([§6 rule 9](docs/implementation-plan.md#6-правила-для-агента)).
2. Language: code comments, commit messages, PR titles and bodies, and issue comments are in English ([§6 rule 10](docs/implementation-plan.md#6-правила-для-агента)).
3. Docs are bilingual: the English `<name>.md` is the main file, the Russian `<name>.ru.md` sits next to it, both cross-linked and changed in the same PR. Existing Russian design docs under `docs/` are edited in Russian for now ([§6 rule 10](docs/implementation-plan.md#6-правила-для-агента)).
4. Don't invent beyond the docs: record the question in [`docs/questions.md`](docs/questions.md), choose the smallest reversible option, mark it `TODO(question-N)` ([§6 rule 1](docs/implementation-plan.md#6-правила-для-агента)).
5. Contracts (`api/openapi.yaml`, `api/document.schema.json`, BPMN in [`docs/process/`](docs/process/)) are not changed without agreement: ask in [`docs/questions.md`](docs/questions.md) first, then open a contract-only PR ([§6 rule 3](docs/implementation-plan.md#6-правила-для-агента)).
6. Database schema changes go through Liquibase changelogs only; no manual DDL; enums follow [`docs/model/entities.md`](docs/model/entities.md) ([§6 rule 4](docs/implementation-plan.md#6-правила-для-агента)).
7. One GitHub sub-issue = one PR, roughly 300–400 lines, with `Closes #N` in the PR body; don't mix plan steps and refactoring ([§6 rule 2](docs/implementation-plan.md#6-правила-для-агента)).
8. Never commit `.idea/`, build outputs or secrets; `deploy/.env` stays local, start from [`.env.example`](deploy/.env.example) ([§6 rule 5](docs/implementation-plan.md#6-правила-для-агента), [`.gitignore`](.gitignore)).
9. Local ports: don't bind new services to 5432–5437, 8080 or 8085. The compose stack uses 8090, 5438 and 8086 on 127.0.0.1 ([deploy/README.md](deploy/README.md#services-and-ports), [§4 step 1.1](docs/implementation-plan.md#шаг-11-каркас-jmix-3--compose--ci)).
10. The frontend calls the API only through the generated client ([§6 rule 6](docs/implementation-plan.md#6-правила-для-агента)).
11. Every PR reports the plan step, the closing issue, how to verify, and flags contract or DB changes ([§7](docs/implementation-plan.md#7-что-сообщать-в-каждом-pr)).
