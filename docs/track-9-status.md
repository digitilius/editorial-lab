# Track 9: bpms.ru pipeline — status and acceptance

[Russian version](track-9-status.ru.md)

Parent issue [#402](https://github.com/digitilius/editorial-lab/issues/402): digest, translation, glossary, and publication in the editorial-lab core for bpms.ru.

## Status (2026-12-26)

| Step | Issue | PR | Title (short) |
| --- | --- | --- | --- |
| 9.0 | [#403](https://github.com/digitilius/editorial-lab/issues/403) | [#419](https://github.com/digitilius/editorial-lab/pull/419) | Contracts and decisions (D1–D6) |
| 9.1 | [#404](https://github.com/digitilius/editorial-lab/issues/404) | [#420](https://github.com/digitilius/editorial-lab/pull/420) | Per-office processes (`OfficeProcess`) and targeted admin deploy |
| 9.2 | [#405](https://github.com/digitilius/editorial-lab/issues/405) | [#421](https://github.com/digitilius/editorial-lab/pull/421) | Polymorphic task projection and `WorkAction` |
| 9.3 | [#406](https://github.com/digitilius/editorial-lab/issues/406) | [#422](https://github.com/digitilius/editorial-lab/pull/422) | `OfficeFeedSource`, `Digest`, `DigestItem` entities and admin views |
| 9.4 | [#407](https://github.com/digitilius/editorial-lab/issues/407) | [#423](https://github.com/digitilius/editorial-lab/pull/423) | Digest collector: RSS/Atom/HTML, LLM summaries, `digest.collect` |
| 9.5 | [#408](https://github.com/digitilius/editorial-lab/issues/408) | [#424](https://github.com/digitilius/editorial-lab/pull/424) | Scheduled process runner (db-scheduler, cron/TZ, duplicate-run guard) |
| 9.6 | [#409](https://github.com/digitilius/editorial-lab/issues/409) | [#425](https://github.com/digitilius/editorial-lab/pull/425) | Digest and candidate selection API, translation process launch |
| 9.7 | [#410](https://github.com/digitilius/editorial-lab/issues/410) | [#426](https://github.com/digitilius/editorial-lab/pull/426) | Weekly digest selection UI and My actions updates |
| 9.8 | [#411](https://github.com/digitilius/editorial-lab/issues/411) | [#427](https://github.com/digitilius/editorial-lab/pull/427) | Writer translation mode |
| 9.9 | [#412](https://github.com/digitilius/editorial-lab/issues/412) | [#428](https://github.com/digitilius/editorial-lab/pull/428) | bpms.ru translation BPMN execution and per-process check waves |
| 9.10 | [#413](https://github.com/digitilius/editorial-lab/issues/413) | [#429](https://github.com/digitilius/editorial-lab/pull/429) | Three-column translation review UI |
| 9.11 | [#414](https://github.com/digitilius/editorial-lab/issues/414) | [#430](https://github.com/digitilius/editorial-lab/pull/430) | Glossary term decisions backend |
| 9.12 | [#415](https://github.com/digitilius/editorial-lab/issues/415) | [#431](https://github.com/digitilius/editorial-lab/pull/431) | Glossary term decision card, journal and approval task UI |
| 9.13 | [#416](https://github.com/digitilius/editorial-lab/issues/416) | [#432](https://github.com/digitilius/editorial-lab/pull/432) | Publication metadata, standards checklist and release-gate preview UI |
| 9.14 | [#417](https://github.com/digitilius/editorial-lab/issues/417) | [#433](https://github.com/digitilius/editorial-lab/pull/433) | `PublicationAdapter` SPI, `publish.article` worker and WordPress REST adapter |
| 9.15 | [#418](https://github.com/digitilius/editorial-lab/issues/418) | this PR | E2E acceptance and bpms.ru office setup |

## Decisions

See D1–D6 in [`architecture/track-9-contracts.md`](architecture/track-9-contracts.md) and the [decisions log](README.md#решения) (latest wins).

## What was delivered (9.15)

- Runtime seed `backend/src/main/resources/processes/digestCycle.bpmn` (copy of contract `docs/process/bpms-digest.bpmn`) with deployed v1 in storage.
- `Step9BpmsRuAcceptanceIntegrationTest` — scheduled digest, selection, parallel `translationCycle`, release gate, publication, glossary BPMN (Docker).
- `deploy/bpms-ru-office-setup.sql` — idempotent PostgreSQL setup for office `bpms-ru`.
- Operator guide: [`bpms-ru-office-setup.ru.md`](bpms-ru-office-setup.ru.md).

## Acceptance

Track 9 is accepted when **9.15** merges: CI green, E2E covers the bpms.ru pipeline, digest deploy is seeded, office setup is documented.

## How to verify

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step9BpmsRuAcceptanceIntegrationTest'
./gradlew test --tests 'com.digitilius.editoriallab.process.ProcessDeployerTest'
./gradlew test --tests 'com.digitilius.editoriallab.process.ArticleCycleProcessStorageSeederIntegrationTest'
./gradlew test --tests 'com.digitilius.editoriallab.security.IsolationRoleTest'
```

E2E requires Docker (Testcontainers). Without Docker the acceptance class is skipped.

Optional: apply `deploy/bpms-ru-office-setup.sql` to a local compose Postgres after migrations; see [deploy/README.md](../deploy/README.md).

## Known limitations

- Real **BPM glossary v0.2** (full multi-sheet file) is not in the repository; import via admin when the editorial owner provides it.
- WordPress credentials are entered only in admin (not in SQL or git).
- WordPress **6.x** upgrade on production bpms.ru may still require manual publication until the site is ready.
- Engine E2E runs in CI with Docker.

## PR checklist

- **Plan step:** Track 9, sub-issue 9.15 ([#418](https://github.com/digitilius/editorial-lab/issues/418)).
- **Closes:** #418.
- **Contracts / DB:** no OpenAPI or BPMN contract file changes; runtime BPMN seed only; SQL is operational, not Liquibase.