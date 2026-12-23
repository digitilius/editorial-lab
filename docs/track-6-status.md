# Track 6: Writer agent — status and acceptance

[Russian version](track-6-status.ru.md)

Parent issue [#310](https://github.com/digitilius/editorial-lab/issues/310) delivers the MVP writer path: agent-authored
version 1, human editor for the rest of the cycle. Sub-issues **6.0–6.21** are merged; sub-issue **6.22**
([#333](https://github.com/digitilius/editorial-lab/issues/333)) adds this page (`Closes #333`). Track 6 is complete when
**6.22** merges; the reviewer closes parent **#310** separately (summary comment on the parent), not via `Closes #310` on
this PR.

## Status (2026-12-22)

| Step | Issue | PR | Title (short) |
| --- | --- | --- | --- |
| 6.0 | [#311](https://github.com/digitilius/editorial-lab/issues/311) | [#334](https://github.com/digitilius/editorial-lab/pull/334) | BPMN v3 writer branch and additive OpenAPI |
| 6.1 | [#312](https://github.com/digitilius/editorial-lab/issues/312) | [#335](https://github.com/digitilius/editorial-lab/pull/335) | SourceDocument and ChatMessage entities |
| 6.2 | [#313](https://github.com/digitilius/editorial-lab/issues/313) | [#336](https://github.com/digitilius/editorial-lab/pull/336) | System agent user and author membership |
| 6.3 | [#314](https://github.com/digitilius/editorial-lab/issues/314) | [#337](https://github.com/digitilius/editorial-lab/pull/337) | Sources API list and note/transcript |
| 6.4 | [#315](https://github.com/digitilius/editorial-lab/issues/315) | [#338](https://github.com/digitilius/editorial-lab/pull/338) | File sources txt, md, docx |
| 6.5 | [#316](https://github.com/digitilius/editorial-lab/issues/316) | [#339](https://github.com/digitilius/editorial-lab/pull/339) | URL sources with SSRF protection |
| 6.6 | [#317](https://github.com/digitilius/editorial-lab/issues/317) | [#340](https://github.com/digitilius/editorial-lab/pull/340) | SourceDocTextProvider and facts.sources |
| 6.7 | [#318](https://github.com/digitilius/editorial-lab/issues/318) | [#341](https://github.com/digitilius/editorial-lab/pull/341) | writerMode start and tWriter projection |
| 6.8 | [#319](https://github.com/digitilius/editorial-lab/issues/319) | [#342](https://github.com/digitilius/editorial-lab/pull/342) | take-over and ASSIGNMENT panel |
| 6.9 | [#320](https://github.com/digitilius/editorial-lab/issues/320) | [#343](https://github.com/digitilius/editorial-lab/pull/343) | Writer prompts platform seeder |
| 6.10 | [#321](https://github.com/digitilius/editorial-lab/issues/321) | [#344](https://github.com/digitilius/editorial-lab/pull/344) | Outline API GET/PUT with revision |
| 6.11 | [#322](https://github.com/digitilius/editorial-lab/issues/322) | [#345](https://github.com/digitilius/editorial-lab/pull/345) | Chat streaming chat.delta and cancel |
| 6.12 | [#323](https://github.com/digitilius/editorial-lab/issues/323) | [#346](https://github.com/digitilius/editorial-lab/pull/346) | proposedChange and decideProposal |
| 6.13 | [#324](https://github.com/digitilius/editorial-lab/issues/324) | [#347](https://github.com/digitilius/editorial-lab/pull/347) | Fix findings from chat findingRefs |
| 6.14 | [#325](https://github.com/digitilius/editorial-lab/issues/325) | [#348](https://github.com/digitilius/editorial-lab/pull/348) | writer draft, destamp, version 1 |
| 6.15 | [#326](https://github.com/digitilius/editorial-lab/issues/326) | [#349](https://github.com/digitilius/editorial-lab/pull/349) | Writer mode and ASSIGNMENT layout |
| 6.16 | [#327](https://github.com/digitilius/editorial-lab/issues/327) | [#350](https://github.com/digitilius/editorial-lab/pull/350) | Frontend sources panel |
| 6.17 | [#328](https://github.com/digitilius/editorial-lab/issues/328) | [#351](https://github.com/digitilius/editorial-lab/pull/351) | Frontend outline editor |
| 6.18 | [#329](https://github.com/digitilius/editorial-lab/issues/329) | [#352](https://github.com/digitilius/editorial-lab/pull/352) | Frontend streaming chat panel |
| 6.19 | [#330](https://github.com/digitilius/editorial-lab/issues/330) | [#353](https://github.com/digitilius/editorial-lab/pull/353) | Frontend suggested edits and fix findings |
| 6.20 | [#331](https://github.com/digitilius/editorial-lab/issues/331) | [#354](https://github.com/digitilius/editorial-lab/pull/354) | Agent draft button and version 1 badge |
| 6.21 | [#332](https://github.com/digitilius/editorial-lab/issues/332) | [#355](https://github.com/digitilius/editorial-lab/pull/355) | End-to-end acceptance test for writer |
| 6.22 | [#333](https://github.com/digitilius/editorial-lab/issues/333) | this PR | Documentation and status for Track 6 |

## Approved decisions (Stanislav, 2026-12-21)

Condensed from parent [#310](https://github.com/digitilius/editorial-lab/issues/310); step **6.0** is also recorded in the
[decisions log](README.md#решения).

- **D1** — BPMN v3: `gwWriter` / `writerMode` → `tWriter` (ASSIGNMENT, `write`) or default → `tDraft`; start variables
  `writerMode`, `writerId`; the core completes `tWriter` after version 1 or on `take-over`; v2 instances keep the old
  deployment. Additive OpenAPI in 6.0 only: `POST …/chat/cancel`, `WorkActionType.write`, `PanelAction.take-over`.
- **D2** — One system `User` (`kind=agent`, no login) plus one `author` membership per office; idempotent on the first
  writer article and in the seed; no `MembershipRole.agent`.
- **D3** — Sources: note, transcript, txt/md/docx (Pandoc), URL (server fetch, SSRF-safe, http/https public IPs, 2 MB,
  jsoup); PDF later; text in DB, files in `ContentStorage`.
- **D4** — Pipeline: outline via chat → one-pass draft → one-pass destamp → version 1 (`authorKind=agent`, `model`,
  `promptVersion`); multi-round self-check and learning from edits → **6.x**.
- **D5** — The agent sends `proposedChange` after the stream (server verifies anchors); the frontend applies it in TipTap
  via auto-fix; `decideProposal(accept)` only marks the message; the server does not mutate the working draft.

## What was delivered

1. **Process** — BPMN v3 deployed (`article-cycle.bpmn`), writer branch, `take-over`, `WriterTaskService` completion
   rules; mirrors [`docs/architecture/processes.md`](architecture/processes.md).
2. **Identity** — `AgentIdentityService`, seed and lazy office agent membership (`author`).
3. **Sources** — `SourceDocument`, kinds, URL policy (`editorial.sources.url.*` in `application.properties`), Pandoc file
   path.
4. **Chat** — SSE streaming, cancel, outline in `Article.outline`, history limits (`editorial.chat.*`).
5. **Writer draft** — `POST …/writer/draft` (async job), prompts `writer.draft` / destamp, version 1 and completes
   `tWriter` → DRAFT.
6. **Proposals** — structural `proposedChange`, client-side apply, accept = metadata only (D5).
7. **Frontend** — Writer panel in ASSIGNMENT/DRAFT, draft job polling (`useWriterDraftJob`, 3 min default timeout),
   `ChatProposalBlock` copy for ASSIGNMENT.
8. **Checks integration** — `SourceDocTextProvider` feeds `facts.sources` (closes Track 4 “empty until Track 6” seam).
9. **Acceptance** — `Step6AcceptanceIntegrationTest` (6.21, PR #355).

### Deferred (6.x)

Multi-round writer self-check, learning from editor edits, PDF sources.

## Acceptance

The writer MVP is accepted when a writer article created via the API can carry a note `SourceDocument`, use streaming chat
(SSE) to refine an outline, call `POST /articles/{id}/writer/draft`, receive version 1 from the agent, land in **DRAFT**
with `tDraft` active and `tWriter` finished, **submit**, run wave 1 (`typography`, `glossary`, `facts`) with
`facts.sources` using real source text, and reach review state. CI runs this through Docker and Testcontainers; without
Docker the acceptance class is skipped.

- `com.digitilius.editoriallab.process.Step6AcceptanceIntegrationTest` — see class Javadoc.
- `@TestPropertySource` sets `editorial.checks.waves.1=typography,glossary,facts` and
  `editorial-lab.checks.facts.sources.enabled=true` for the facts path.

## How to verify

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step6AcceptanceIntegrationTest'
```

- Docker required for a non-skip run; full PR gate `./gradlew build` in CI.
- Track 5 acceptance (`Step5AcceptanceIntegrationTest`) remains valid; Track 6 does not replace it.
- Optional manual smoke: compose stack per [deploy/README.md](../deploy/README.md), create a writer article, exercise the
  Writer UI path.

## Configuration flags

| Property | Role in tests / ops |
| --- | --- |
| `editorial.engine.worker.enabled` | External job runner (on in `Step6AcceptanceIntegrationTest`; manual `pollOnce()` in tests) |
| `editorial.engine.worker.poll-interval` | Runner schedule (acceptance uses `PT1H`, explicit poll) |
| `db-scheduler.enabled` | Check-block jobs (on in Step 6 acceptance; long poll interval, manual drain in tests) |
| `editorial-lab.checks.facts.sources.enabled` | Enables `facts.sources` LLM block (on in acceptance) |
| `editorial.sources.url.*` | SSRF-safe URL fetch limits for source documents |
| `editorial.chat.history.max-messages` / `.max-chars` | Chat context window for writer chat |

Wave check lists (`editorial.checks.waves.*`) are configured per test profile; Step 6 acceptance overrides wave 1 via
`@TestPropertySource`.

## Known limitations

- No synchronous **429** quota preflight in `POST /writer/draft`; async gateway quota failures fail the job.
- Draft job **waiting** state is not persisted across page reload; clicking again returns **409** “already in progress”
  and resumes waiting.
- A **failed** draft job sends no SSE event; the UI relies on polling and a **3-minute** timeout.
- A proposal with a **stale anchor** cannot be accepted (can still be rejected); in the assignment state proposals show
  «Правку можно применить в редакторе текста».
- **Sources** and **outline** in the draft-state «Писатель» panel remain editable.

**Deferred (6.x):** multi-round writer self-check, learning from edits, PDF sources.

`Step6AcceptanceIntegrationTest` runs in CI with Docker only (skipped locally without Docker).

## PR checklist (implementation plan §7)

- **Plan step:** Track 6, sub-issue 6.22 ([#333](https://github.com/digitilius/editorial-lab/issues/333)).
- **Closes:** [#333](https://github.com/digitilius/editorial-lab/issues/333) only (parent **#310** closed by the reviewer after merge).
- **Contract / DB / BPMN:** unchanged.
- **How to verify:** read this status page (EN/RU); link click-through; `Step6AcceptanceIntegrationTest` unchanged in CI.
- **Note:** docs-only PR; bilingual pair in one PR.