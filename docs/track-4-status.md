# Track 4: LLM gateway — status and acceptance

[Russian version](track-4-status.ru.md)

Parent issue [#249](https://github.com/digitilius/editorial-lab/issues/249) covers the LLM gateway of
Editorial Lab on top of the Jmix add-on
[`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection). The contract is
[`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md) (Russian). Sub-issue
**4.8** ([#258](https://github.com/digitilius/editorial-lab/issues/258)) adds this page (`Closes #258`);
the parent is closed explicitly.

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
version to retired with a mandatory comment (a fix is a new draft). Local seed data (`editorial.seed.enabled`)
creates the platform prompt `check.style_stamps` with one approved synthetic version.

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
- Not in Track 4: SSE relay of `chat.delta`, `AuditQuota`, `CheckRun.promptVersions`, `ChatMessage.promptVersion`,
  mapping gateway exceptions to check-engine exceptions, the LLM check blocks themselves.

## PR checklist (implementation plan §7)

- **Plan step:** Track 4, sub-issue 4.8 ([#258](https://github.com/digitilius/editorial-lab/issues/258)).
- **Closes:** [#258](https://github.com/digitilius/editorial-lab/issues/258); the parent #249 is closed explicitly.
- **Contract / DB / BPMN:** no changes in this PR (documentation only).
- **Data:** synthetic only.
