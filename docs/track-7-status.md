# Track 7: Admin UI and BPMN editor — status and acceptance

[Russian version](track-7-status.ru.md)

Parent issue [#357](https://github.com/digitilius/editorial-lab/issues/357): Jmix admin screens and an embedded BPMN editor for the platform process. Sub-issues **7.0–7.16** are merged; sub-issue **7.17**
([#375](https://github.com/digitilius/editorial-lab/issues/375)) adds this page (`Closes #375`). Track 7 is complete when **7.17** merges; the coordinator closes parent **#357** separately, not via `Closes #357` on this PR.

## Status (2026-12-23)

| Step | Issue | PR | Title (short) |
| --- | --- | --- | --- |
| 7.0 | [#358](https://github.com/digitilius/editorial-lab/issues/358) | [#376](https://github.com/digitilius/editorial-lab/pull/376) | Contracts and decisions (D1–D3) |
| 7.1 | [#359](https://github.com/digitilius/editorial-lab/issues/359) | [#377](https://github.com/digitilius/editorial-lab/pull/377) | `flowable-bpmn-editor` npm package / Docker build |
| 7.2 | [#360](https://github.com/digitilius/editorial-lab/issues/360) | [#378](https://github.com/digitilius/editorial-lab/pull/378) | Vaadin wrapper and Processes screen |
| 7.3 | [#361](https://github.com/digitilius/editorial-lab/issues/361) | [#379](https://github.com/digitilius/editorial-lab/pull/379) | Editor toolbar |
| 7.4 | [#362](https://github.com/digitilius/editorial-lab/issues/362) | [#380](https://github.com/digitilius/editorial-lab/pull/380) | `ProcessDefinition` / `ProcessVersion` + seed v1 |
| 7.5 | [#363](https://github.com/digitilius/editorial-lab/issues/363) | [#381](https://github.com/digitilius/editorial-lab/pull/381) | Org model: moddle `editlab` + «Исполнитель» |
| 7.6 | [#364](https://github.com/digitilius/editorial-lab/issues/364) | [#382](https://github.com/digitilius/editorial-lab/pull/382) | Org model: providers, cleanup, RU labels |
| 7.7 | [#365](https://github.com/digitilius/editorial-lab/issues/365) | [#383](https://github.com/digitilius/editorial-lab/pull/383) | Server BPMN validation |
| 7.8 | [#366](https://github.com/digitilius/editorial-lab/issues/366) | [#384](https://github.com/digitilius/editorial-lab/pull/384) | Process list and version history UI |
| 7.9 | [#367](https://github.com/digitilius/editorial-lab/issues/367) | [#385](https://github.com/digitilius/editorial-lab/pull/385) | Admin deploy + `ProcessDeployer` guard |
| 7.10 | [#368](https://github.com/digitilius/editorial-lab/issues/368) | [#386](https://github.com/digitilius/editorial-lab/pull/386) | Usage (`UsageRecord`) screen |
| 7.11 | [#369](https://github.com/digitilius/editorial-lab/issues/369) | [#387](https://github.com/digitilius/editorial-lab/pull/387) | Office card: limit and usage tab |
| 7.12 | [#370](https://github.com/digitilius/editorial-lab/issues/370) | [#388](https://github.com/digitilius/editorial-lab/pull/388) | «Test connection» on LLM connections |
| 7.13 | [#371](https://github.com/digitilius/editorial-lab/issues/371) | [#389](https://github.com/digitilius/editorial-lab/pull/389) | Prompt version diff and usage |
| 7.14 | [#372](https://github.com/digitilius/editorial-lab/issues/372) | [#390](https://github.com/digitilius/editorial-lab/pull/390) | Check runs and queue with restart |
| 7.15 | [#373](https://github.com/digitilius/editorial-lab/issues/373) | [#391](https://github.com/digitilius/editorial-lab/pull/391) | Articles read-only support view |
| 7.16 | [#374](https://github.com/digitilius/editorial-lab/issues/374) | [#392](https://github.com/digitilius/editorial-lab/pull/392) | Acceptance (`Step7AcceptanceIntegrationTest`) + UI fixes |
| 7.17 | [#375](https://github.com/digitilius/editorial-lab/issues/375) | this PR | Documentation and status |

## Approved decisions (Stanislav, 2026-12-23)

Condensed from step **7.0** in the [decisions log](README.md#решения) and [`architecture/admin-ui.md`](architecture/admin-ui.md) §«Трек 7» — not a full copy of the journal.

- **D1** — BPMN source of truth in the DB; classpath seed = version 1; validate → deploy the validated version to **all offices**; `ProcessDeployer` uses `ProcessDefinition.deployedVersion`, not stale classpath; single platform process `mvpArticleCycle`; per-office definitions and editor ACL **deferred**.
- **D2** — Thin org model: `editlab:executor` maps to Flowable assignee/candidateGroups; no pool entities; runtime unchanged; round-trip preserves unknown `editlab:*`.
- **D3** — Ops admin: usage screen, office limit/tab, test LLM connection, prompt diff/usage, runs/queue restart, read-only articles; **deferred:** ₽ enforcement, Entity Log addon config, platform starter dictionaries screen.

## What was delivered

1. **Editor (7.1–7.3)** — Vendored `@digitilius/flowable-bpmn-editor`, Vaadin `FlowableBpmnEditor`, toolbar, admin-only Processes route.
2. **Storage & seed (7.4)** — `ProcessDefinition` / `ProcessVersion`, immutable XML versions, v1 seed from `backend/src/main/resources/processes/article-cycle.bpmn`.
3. **Org model (7.5–7.6)** — moddle `editlab`, executor property, Flowable mapping, Russian UI labels.
4. **Validation (7.7)** — `ArticleCycleBpmnValidator`, `validationResult`, `validated` status.
5. **Versions UI (7.8)** — List, history, validate/deploy actions.
6. **Deploy & startup (7.9)** — `ProcessVersionDeployService` to all offices; `ProcessDeployer.resolveTarget()` from DB deployed version; acceptance proves restart does not roll back admin deploy.
7. **Operational screens (7.10–7.15)** — Usage; office `monthlyLimitRub` + usage tab; LLM test connection; prompt diff/where-used; `CheckRunListView` retry run + queue job; read-only articles.
8. **Acceptance & fixes (7.16)** — `Step7AcceptanceIntegrationTest` (real Flowable via Testcontainers); `ProcessesViewUiTest`, `LegacyAdminViewsOpenUiTest`, `AdminScreensAccessTest` (including `editlab_User.list` / detail). Fixes: remove unsupported `<messageBundle/>` (processes, office list, LLM traces, invite dialog); `ProcessesView` data loaders use `target = Target.DATA_LOADER`.

### Deferred (beyond 7.0–7.17)

₽ quota **enforcement**; Entity Log audit addon setup; platform starter dictionaries screen; per-office BPMN and editor ACL (D1). Separate **«Квоты»** screen ([`admin-ui.md`](architecture/admin-ui.md) §6) is not part of Track 7. Queue **«Снять блокировку»** (clear stale `picked` / worker lock) — **deferred**; **7.14** ships **«Перезапустить»** only (`CheckRunAdminService.retryQueueJob` reschedules an unpicked failed row now and resets `consecutive_failures`; a picked job is refused).

## Acceptance

Track 7 is accepted when the admin can load the platform BPMN, edit it (invalid and valid cases), validate, save, deploy, and a restart does not replace the admin deployment with classpath seed; a new article runs on the deployed BPMN. CI runs this through Docker and Testcontainers; without Docker the acceptance class is skipped.

- `com.digitilius.editoriallab.process.Step7AcceptanceIntegrationTest` — extends `AbstractEngineIntegrationTest`.
- Tracks 5 and 6 acceptance tests remain valid.

## How to verify

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step7AcceptanceIntegrationTest'
```

- Read this status page and the [Russian version](track-7-status.ru.md); click through issues/PRs, [decisions log](README.md#решения), [`architecture/admin-ui.md`](architecture/admin-ui.md), [`implementation-plan.md`](implementation-plan.md).
- Optional manual smoke: compose stack per [deploy/README.md](../deploy/README.md), Jmix admin → Processes, Usage, check runs, etc.

## Known limitations

- **`api/openapi.yaml` and BPMN contract files unchanged** on Track 7.
- **Queue restart vs unlock:** only **«Перезапустить»** is implemented for failed runs and eligible queue rows; **«Снять блокировку»** for a stale `picked` job is **deferred** (design text in [`admin-ui.md`](architecture/admin-ui.md) §8).
- **₽:** display and limit fields without automatic LLM block (D3).
- **7.16 defect fixes** above are shipped in 7.16, not open work.

## PR checklist (implementation plan §7)

- **Plan step:** Track 7, sub-issue 7.17 ([#375](https://github.com/digitilius/editorial-lab/issues/375)).
- **Closes:** [#375](https://github.com/digitilius/editorial-lab/issues/375) only (parent **#357** closed by the coordinator after merge).
- **Contract / DB / BPMN:** unchanged.
- **How to verify:** read status pages (EN/RU); link click-through; `Step7AcceptanceIntegrationTest` unchanged in CI.
- **Note:** docs-only PR; bilingual pair in one PR.
