# Track 3: check engine — wave 1 status and acceptance

[Russian version](track-3-status.ru.md)

Parent issue [#181](https://github.com/digitilius/editorial-lab/issues/181) covers the full Track 3
check engine. This page records **wave 1** (deterministic blocks, no LLM) and sub-issue **3.19**
([#199](https://github.com/digitilius/editorial-lab/issues/199)) API acceptance only. Parent #181
stays open until it is closed explicitly.

## Status (2026-12-18)

Sub-issues 3.1–3.18 are merged; **3.19** ([#199](https://github.com/digitilius/editorial-lab/issues/199))
delivers the wave 1 acceptance test and this status page in the current PR (`Closes #199`).

| Step | Issue | Title |
| --- | --- | --- |
| 3.1 | [#182](https://github.com/digitilius/editorial-lab/issues/182) | CheckRun entity |
| 3.2 | [#183](https://github.com/digitilius/editorial-lab/issues/183) | Finding, Anchor and Source entities |
| 3.3 | [#184](https://github.com/digitilius/editorial-lab/issues/184) | Discussion and EditorialMemory entities |
| 3.4 | [#185](https://github.com/digitilius/editorial-lab/issues/185) | Add db-scheduler |
| 3.5 | [#95](https://github.com/digitilius/editorial-lab/issues/95) | Clean up unused imports and staged files |
| 3.6 | [#186](https://github.com/digitilius/editorial-lab/issues/186) | CheckBlock SPI and registry |
| 3.7 | [#187](https://github.com/digitilius/editorial-lab/issues/187) | Check input and anchors |
| 3.8 | [#188](https://github.com/digitilius/editorial-lab/issues/188) | Enqueue check runs |
| 3.9 | [#189](https://github.com/digitilius/editorial-lab/issues/189) | Check worker |
| 3.10 | [#190](https://github.com/digitilius/editorial-lab/issues/190) | Re-anchor findings on commit |
| 3.11 | [#191](https://github.com/digitilius/editorial-lab/issues/191) | Check run API |
| 3.12 | [#192](https://github.com/digitilius/editorial-lab/issues/192) | Findings list API |
| 3.13 | [#193](https://github.com/digitilius/editorial-lab/issues/193) | Finding decisions and memory API |
| 3.14 | [#194](https://github.com/digitilius/editorial-lab/issues/194) | Manual findings and discussion API |
| 3.15 | [#195](https://github.com/digitilius/editorial-lab/issues/195) | typography.rules block |
| 3.16 | [#196](https://github.com/digitilius/editorial-lab/issues/196) | glossary.dictionary block |
| 3.17 | [#197](https://github.com/digitilius/editorial-lab/issues/197) | style.repeats block |
| 3.18 | [#198](https://github.com/digitilius/editorial-lab/issues/198) | style.long-sentences block |
| 3.19 | [#199](https://github.com/digitilius/editorial-lab/issues/199) | Track 3 acceptance |

## Wave 1 scope

Four **deterministic** check blocks, three **check types** (`typography`, `glossary`, `style`),
enqueue via **db-scheduler** (`CheckBlockTaskNames.EXECUTE_BLOCK`), worker persistence and OpenAPI
surfaces from 3.8–3.14. No LLM blocks (`facts`, `requirements`), no BPMN process integration, no
findings UI (Track 2).

| Block id | Check type | Role |
| --- | --- | --- |
| `typography.rules` | typography | Russian quotes, dash/nbsp rules from office `typographyRules` |
| `glossary.dictionary` | glossary | Office-linked glossary dictionary |
| `style.repeats` | style | Nearby and frequent word repeats |
| `style.long-sentences` | style | Runs of long sentences (document-scoped) |

### Defaults and matching rules (wave 1)

- **Glossary:** canonical form is `preferred` if set, otherwise `term`; triggers are `term` plus
  `variants` minus canonical; **exact surface form**, no lemmatization (lemmatization deferred).
- **Typography:** pattern-based on block plain text; `autoFix` where defined (e.g. straight quotes
  around Cyrillic).
- **Repeats:** **exact word form**, case-insensitive; nearby window 12 words; `style.repeats` expands
  changed blocks by ±1 neighbour itself (the run scheduler does not).
- **Long sentences:** sentence length by **word count**; `longMinWords = 25`, `minRunLength = 3`
  consecutive long sentences.

## What the acceptance test proves

Class `Track3Wave1AcceptanceApiTest` (PKCE, `OpenApiResponseValidator`, synthetic data only):

1. **`wave1FullRunOverHttp`** — Editor configures office (enabled checks, linked glossary). Author
   commits fixture `track3-wave1-acceptance.json`, starts full runs for all three types, jobs appear
   in `scheduled_tasks`, tests drain via `CheckBlockJobHandler`, then assert run passport, run detail,
   and findings (typography with `autoFix`, glossary on heading **Kafka**, style findings).
2. **`editorDecisionsMemoryAndSuppression`** — Pick typography finding over HTTP; fingerprint from DB;
   editor `reject` + `remember`; memory list; re-run typography and assert suppressed quote absent
   from open findings; author `remember` → `403 ROLE_REQUIRED`.
3. **`manualFindingAndDiscussionOnCheckedArticle`** — Manual comment and discussion on an article
   that already has automated findings.
4. **`reanchorAfterNewCommit`** — After wave 1 on v1, commit v2 with edited context around the same
   quote; per-version findings list shows anchor on v1 vs updated `versionId` on v2.
5. **`changedBlocksScopeAfterPriorDoneRun`** — After full runs on v1, commit v2 changing only the
   list paragraph; default scope `changed_blocks`, `blockIds` in DB; drain; finding counts on
   unchanged blocks stable; second run with no text change completes immediately with `blockIds` `[]`.
6. **`permissionsSmoke`** — Peer author and cross-office `404`, unauthenticated `401`, editor sees
   author findings (details in sibling API integration tests).

### Test design note

Default test profile keeps `db-scheduler.enabled=false`, so enqueue would only log errors. Acceptance
uses `@TestPropertySource` with scheduler **enabled** and `polling-interval=PT1H` so
`POST .../runs` writes `scheduled_tasks` rows but CI never relies on polling. Tests read rows for
each `runId:blockDescriptorId` and call `CheckBlockJobHandler.execute(payload, 0)` — the same entry
point db-scheduler uses (including `SystemAuthenticator`).

## How to verify

```bash
cd backend
timeout 480 env GITHUB_ACTOR=stasmakarov ./gradlew test --tests '*Track3Wave1Acceptance*' --offline --no-daemon
./gradlew spotlessCheck
```

Full gate: CI `./gradlew build` on the PR.

## Known limitations (engine / wave 1)

- **Fixed in this PR:** check blocks run on a virtual thread that does not inherit the caller's
  security context, and `ctx.cancelled()` reads the run status through `DataManager`. Before the fix
  every wave 1 block failed with "Authentication is not set" and the run ended as `failed`. The worker
  now runs the block as system (`SystemAuthenticator.withSystem`). Only the end-to-end acceptance
  exposed this: earlier worker tests used test blocks that never call `ctx.cancelled()`.
- Inline `code` marks are not visible in `blockText` (plain-text index skips code content).
- `blockquote` paragraphs are scanned like body text.
- Sentence splitting uses regex; abbreviations such as «т.д.» can split incorrectly.
- Deep-nesting edge case for long-sentence runs is deferred.
- With `db-scheduler.enabled=false`, failed enqueue is only logged; operations should enable the
  scheduler in deployed environments.

## Out of scope (Track 3 wave 1 / this PR)

- LLM blocks, `facts` / `requirements` checks, BPMN-driven process hooks (Track 5).
- Findings margin UI (Track 2).
- Compose manual checklist (acceptance is API + engine only; `editorial.engine.enabled=false` in
  default tests).

## PR checklist (implementation plan §7)

- **Plan step:** Track 3, sub-issue 3.19 ([#199](https://github.com/digitilius/editorial-lab/issues/199)).
- **Closes:** [#199](https://github.com/digitilius/editorial-lab/issues/199) only (not #181).
- **Verify:** Gradle command above; CI full build.
- **Contract / DB / BPMN:** no changes.
- **Data:** synthetic fixtures and test users only.