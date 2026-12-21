# Track 4: LLM gateway — status and acceptance

[Russian version](track-4-status.ru.md)

Parent issue [#249](https://github.com/digitilius/editorial-lab/issues/249) covers the LLM gateway of
Editorial Lab on top of the Jmix add-on
[`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection). The contract is
[`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md) (Russian). Sub-issue
**4.8** ([#258](https://github.com/digitilius/editorial-lab/issues/258)) adds this page (`Closes #258`);
the parent is closed explicitly. Part 2 below covers the three LLM check blocks (parent issue
[#293](https://github.com/digitilius/editorial-lab/issues/293)); gateway details remain in Part 1.

## Part 1: LLM gateway (parent [#249](https://github.com/digitilius/editorial-lab/issues/249))

## Status (2026-12-20)

Add-on `online.digitilius:llm-connection-*` is public on GitHub Packages (`0.2.0`, `0.2.1`); public CI and
forks resolve it with the standard `GITHUB_TOKEN`.

| Step | Issue | Title |
| --- | --- | --- |
| 4.0 | [#250](https://github.com/digitilius/editorial-lab/issues/250) | Add-on dependency, encryption password |
| 4.1 | [#251](https://github.com/digitilius/editorial-lab/issues/251) | Entities: `ModelConnection`, `UsageRecord`, `Prompt`, `PromptVersion`, `LlmTrace` |
| 4.2 | [#252](https://github.com/digitilius/editorial-lab/issues/252) | Gateway SPI, connection resolver, prompt registry |
| 4.3 | [#253](https://github.com/digitilius/editorial-lab/issues/253) | `LlmGateway.call()`: retries, structured output, `UsageRecord` |
| 4.4 | [#254](https://github.com/digitilius/editorial-lab/issues/254) | `LlmGateway.stream()` with usage accounting |
| 4.5 | [#255](https://github.com/digitilius/editorial-lab/issues/255) | Prompt version workflow and admin screens |
| 4.6 | [#256](https://github.com/digitilius/editorial-lab/issues/256) | `LlmTrace` debug journal |
| 4.7 | [#257](https://github.com/digitilius/editorial-lab/issues/257) | BYOK: `byok.key.failed` event, REST, admin screen |
| 4.8 | [#258](https://github.com/digitilius/editorial-lab/issues/258) | Documentation |

## What the gateway does

- **Connection order:** the office's own (BYOK) active connection, then `OfficeSettings.defaultModelConnection`,
  then the platform connection. A failing BYOK key (401/403) never falls back silently to the platform key:
  the call fails with `byokKeyFailed` and the office gets a `byok.key.failed` event (SSE topic `office:{id}`,
  one per connection per dedupe window).
- **Prompts:** only the approved `PromptVersion` is used; an office prompt without an approved version falls back
  to the platform prompt; none approved means `PromptNotApprovedException`.
- **Calls:** two retries on transient errors (2 s, 8 s), one repair request on invalid structured output,
  a `UsageRecord` for every attempt, no texts in logs.
- **Streaming** (writer and chat only): tokens are replayed to late subscribers, `cancel()` keeps the partial
  text, one `UsageRecord` per stream (provider usage, or an estimate with `estimated=true`), a 10-minute total
  deadline, no retries inside the gateway. `LlmStream.interrupted()` tells the caller that the answer was cut by a
  cancel.
- **Quota:** `QuotaHook` always allows in the MVP.
- **LlmTrace:** full request and response per attempt, only when `OfficeSettings.llmTraceEnabled` is on (off by
  default, changed by the platform admin only), purged after 14 days.

## Configuration

| Property | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` → `digitilius.llm.encryption-password` | dev value | Encrypts stored API keys; at least 32 characters in the `prod` profile |
| `digitilius.llm.retry.max-attempts` | `1` | Add-on level retries (the gateway does its own) |
| `digitilius.llm.timeout.read` | `120s` | Add-on read timeout |
| `editorial.llm.retry.backoffs` | `2s,8s` | Gateway retry delays |
| `editorial.llm.retry.max-retry-after` | `30s` | Upper bound for a provider `Retry-After` |
| `editorial.llm.stream.timeout` | `10m` | Total stream deadline |
| `editorial.llm.byok-failed-event.dedupe-window` | `10m` | One `byok.key.failed` event per connection per window |
| `EDITORIAL_LLM_TRACE_RETENTION` → `editorial.llm.trace.retention` | `14d` | Retention of `LlmTrace` rows |
| `EDITORIAL_LLM_TRACE_CLEANUP_INTERVAL` → `editorial.llm.trace.cleanup-interval` | `6h` | Interval of the purge task |

### Connections

- **Platform connections** (`office = null`) and any office connection: Jmix admin screen «Подключения к моделям»
  (platform admin only). The key field is write-only; an empty field keeps the stored key.
- **Office BYOK:** the office editor uses `GET/PUT /api/v1/offices/{id}/model-connection`. The key is write-only and
  the response carries only a mask; with several rows, the newest active office connection is the current one.

### Prompts

Admin screen «Промпты»: draft → on review → approved → retired. Text, model and params are immutable after review;
approving a version retires the previous approved one; reviewer = author only gives a warning; reject moves the
version to retired with a mandatory comment (a fix is a new draft). On every application start,
`PlatformCheckPromptSeeder` ensures the four platform check prompts exist with a single approved v1 when the
database has no versions yet (see Part 2). It does not depend on `editorial.seed.enabled` and never overwrites
existing prompt versions. Office prompt workflow on the admin screen «Промпты» is unchanged.

## How to verify

```bash
cd backend
GITHUB_ACTOR=<your GitHub user> ./gradlew test --tests '*llm.*' --tests '*PromptVersion*' \
  --tests '*LlmTrace*' --tests '*ModelConnection*' --tests '*ByokKeyFailed*' --tests '*AdminScreensAccessTest'
./gradlew spotlessCheck
```

Full gate: CI `./gradlew build` on the PR.

## Open points

See [`questions.md`](questions.md) (question-2 to question-5) for the details.

- REST uses the newest active office connection while the resolver picks the oldest eligible one.
- `ModelHint` `CHEAP`/`STRONG` is not mapped to models yet (hints fall through to the prompt/connection model).
- No reserve platform connection when the platform key fails.
- The add-on read timeout (120 s) is shorter than the gateway stream deadline (10 min).
- «Проверить подключение» in the admin screen (the add-on has `ping`) is not wired.
- `dataLeavesRussia` treats every current add-on provider as foreign.
- Not in Track 4: SSE relay of `chat.delta`, `AuditQuota`, `CheckRun.promptVersions`, `ChatMessage.promptVersion`.

## PR checklist (implementation plan §7)

- **Plan step:** Track 4, sub-issue 4.8 ([#258](https://github.com/digitilius/editorial-lab/issues/258)).
- **Closes:** [#258](https://github.com/digitilius/editorial-lab/issues/258); the parent #249 is closed explicitly.
- **Contract / DB / BPMN:** no changes in this PR (documentation only).
- **Data:** synthetic only.

## Part 2: LLM check blocks (parent [#293](https://github.com/digitilius/editorial-lab/issues/293))

Specs: [`architecture/contracts/check-block.md`](architecture/contracts/check-block.md), [`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md), [`model/states-and-checks.md`](model/states-and-checks.md), [`architecture/check-orchestration.md`](architecture/check-orchestration.md). Parent [#293](https://github.com/digitilius/editorial-lab/issues/293) closes when sub-issue **4.16** ([#301](https://github.com/digitilius/editorial-lab/issues/301)) is merged.

### Status (2026-12-21)

Sub-issues **4.9–4.15** are merged on `main`; **4.16** is this PR (`Closes #301`).

| Step | Issue | Title | PR |
| --- | --- | --- | --- |
| 4.9 | [#294](https://github.com/digitilius/editorial-lab/issues/294) | Check engine support for LLM blocks | [#302](https://github.com/digitilius/editorial-lab/pull/302) |
| 4.10 | [#295](https://github.com/digitilius/editorial-lab/issues/295) | Shared LLM check block base | [#303](https://github.com/digitilius/editorial-lab/pull/303) |
| 4.11 | [#296](https://github.com/digitilius/editorial-lab/issues/296) | Idempotent startup seeder for platform check prompts | [#304](https://github.com/digitilius/editorial-lab/pull/304) |
| 4.12 | [#297](https://github.com/digitilius/editorial-lab/issues/297) | `style.stamps` block | [#305](https://github.com/digitilius/editorial-lab/pull/305) |
| 4.13 | [#298](https://github.com/digitilius/editorial-lab/issues/298) | `requirements.coverage` block | [#306](https://github.com/digitilius/editorial-lab/pull/306) |
| 4.14 | [#299](https://github.com/digitilius/editorial-lab/issues/299) | `facts.sources` block | [#307](https://github.com/digitilius/editorial-lab/pull/307) |
| 4.15 | [#300](https://github.com/digitilius/editorial-lab/issues/300) | End-to-end acceptance test for LLM check blocks | [#308](https://github.com/digitilius/editorial-lab/pull/308) |
| 4.16 | [#301](https://github.com/digitilius/editorial-lab/issues/301) | Documentation and status for LLM check blocks | this PR |

### The three blocks

| Block id | Check type | Engine | Wave | Prompts | Notes |
| --- | --- | --- | --- | --- | --- |
| `style.stamps` | style | HYBRID (classpath hint list `checks/stamps/ru.txt` + LLM) | 1 | `check.style_stamps` | Findings: `style`, **advisory**; does not block «ready to release». |
| `requirements.coverage` | requirements | LLM | 2 | `check.requirements` | No `requirementsText` → `skipped_no_input`. Findings: `requirement`, **mandatory** for `partly` / `not_met`; `met` in report only. |
| `facts.sources` | facts | LLM | 2 | `check.facts_inventory`, `check.facts_sources` | Two-step inventory then verification. No usable sources (see D2) → inventory-only report, no findings. Findings: `LIKELY_FALSE` **mandatory**, `UNVERIFIED` **advisory**; `confirmed_source` report only. |

Shared implementation: package `com.digitilius.editoriallab.checks.llm` (`LlmCheckSupport`, `LlmFindingDraftSupport`, …), JSON Schemas in `backend/src/main/resources/checks/schemas/`, prompt bodies in `backend/src/main/resources/checks/prompts/`. LLM calls use `BlockContext.callContext()` for `LlmGateway` (`office`, `article`, `run`, `blockId`, initiator membership when present, `purpose=CHECK`). Gateway errors are mapped by `LlmCheckExceptionMapper` (`connectionNotConfigured`, quota, invalid structured output, transient/BYOK/context errors, and others).

### Configuration

| Property | Default (`application.properties`) | Purpose |
| --- | --- | --- |
| `editorial-lab.checks.style.stamps.enabled` | `true` | Registers `style.stamps` (`false` in test profile). |
| `editorial-lab.checks.style.stamps.max-batch-chars` | `6000` | Batch size for HYBRID LLM calls per run. |
| `editorial-lab.checks.style.stamps.max-llm-calls-per-run` | `32` | Hard cap; exceeding fails the block. |
| `editorial-lab.checks.requirements.coverage.enabled` | `true` | Registers `requirements.coverage` (`false` in tests). |
| `editorial-lab.checks.facts.sources.enabled` | `true` | Registers `facts.sources` (`false` in tests). |

Model calls from checks use `ModelHint.DEFAULT` (`TODO(question-3)` in `LlmCheckSupport`; `TODO(question)` in `ModelSelector.mapHint` — see [`questions.md`](questions.md), question-3).

### Platform prompt seeding (D4)

At `ApplicationReadyEvent`, `PlatformCheckPromptSeeder` ensures platform prompts `check.style_stamps`, `check.requirements`, `check.facts_inventory`, `check.facts_sources`: creates the `Prompt` row if missing, adds **one** `APPROVED` v1 from classpath `.md` when **no** versions exist (`author` null, `model` null), all Spring profiles including CI. Does not overwrite existing versions; placeholder sets are frozen in `PlatformCheckPromptCatalog` (`blocks`/`stamps`, `requirements`/`text`, `blocks`, `claims`/`sources`).

### Behaviour without a model connection (D1)

If the connection resolver returns `connectionNotConfigured`, the block fails with a clear `error` on the block report (no silent skip). **Wave 1:** a failed `style.stamps` leaves the STYLE `CheckRun` **done** when `style.repeats` and `style.long-sentences` succeed. **Wave 2:** a failed `requirements` or `facts` run stays **failed** and blocks «ready to release» until an **editor** override with a mandatory reason (`Step415LlmChecksAcceptanceApiTest`). No OpenAPI change.

Block-level skip (not connection): `skipped_no_input` / `skipped_no_prompt` in report JSON; run finalize treats them as terminal non-failures. Internal block success status `ok` maps to API `done`. All blocks skipped ⇒ run **done**.

### Decisions (2026-12-21, parent #293)

1. **D1** — Missing connection fails the block; wave 2 failed runs block ready until editor override; wave 1 `style.stamps` failure still leaves STYLE run done; no OpenAPI change.
2. **D2** — `SourceDocTextProvider` seam; empty in production until Track 6 `SourceDocument`; `facts.sources` inventory-only without sources; fake provider in tests; no web search.
3. **D3** — `ModelHint.DEFAULT` everywhere; question-3 stays open.
4. **D4** — Prompts and JSON schemas in resources; idempotent `PlatformCheckPromptSeeder` as above.

### How to verify

Acceptance for LLM check blocks: `com.digitilius.editoriallab.api.Step415LlmChecksAcceptanceApiTest` (Docker-less; does not use Testcontainers). Track 5 acceptance `Step5AcceptanceIntegrationTest` is unchanged and still Docker-based (CI only).

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.api.Step415LlmChecksAcceptanceApiTest'
./gradlew test --tests '*Step49*' --tests '*Step410*' --tests '*Step412*' --tests '*Step413*' --tests '*Step414*'
./gradlew test --tests 'com.digitilius.editoriallab.checks.llm.PlatformCheckPromptSeederIntegrationTest'
./gradlew spotlessCheck
```

Gateway regression (Part 1):

```bash
GITHUB_ACTOR=<your GitHub user> ./gradlew test --tests '*llm.*' --tests '*PromptVersion*' \
  --tests '*LlmTrace*' --tests '*ModelConnection*' --tests '*ByokKeyFailed*' --tests '*AdminScreensAccessTest'
```

Full gate: CI `./gradlew build` on the PR.

### Open items (Part 2)

- **question-3:** `CHEAP` / `STRONG` model mapping (`questions.md`).
- **Track 6:** `SourceDocument` and a real `SourceDocTextProvider` for `facts.sources` verification.
- **Large inputs:** `style.stamps` batches by `max-batch-chars` and caps LLM calls; no general chunking strategy documented beyond these limits.
- **Out of scope:** web search in facts, risks, AI-signal level 2 (unchanged).

### PR checklist (implementation plan §7)

- **Plan step:** Track 4, sub-issue 4.16 ([#301](https://github.com/digitilius/editorial-lab/issues/301)); closes parent [#293](https://github.com/digitilius/editorial-lab/issues/293) when merged with 4.9–4.15.
- **Closes:** [#301](https://github.com/digitilius/editorial-lab/issues/301).
- **Contract / DB / BPMN:** no.
- **Data:** synthetic only (acceptance fixture `step415-llm-acceptance.json`).
