# Track 5: Full article cycle — status and acceptance

[Russian version](track-5-status.ru.md)

Parent issue [#270](https://github.com/digitilius/editorial-lab/issues/270) delivers the MVP article process on the
external Flowable engine: BPMN v2, check waves, verification, release, guards with override, and reject. Sub-issue
**5.9** ([#280](https://github.com/digitilius/editorial-lab/issues/280)) adds this page and
`Step5AcceptanceIntegrationTest` (`Closes #280`). The parent stays **open** until **5.10** (Flowset Control) lands or
is explicitly deferred.

## Status (2026-12-20)

| Step | Issue | PR | Title (short) |
| --- | --- | --- | --- |
| 5.0 | [#271](https://github.com/digitilius/editorial-lab/issues/271) | [#282](https://github.com/digitilius/editorial-lab/pull/282) | BPMN v2 artifact and design |
| 5.1 | [#272](https://github.com/digitilius/editorial-lab/issues/272) | [#283](https://github.com/digitilius/editorial-lab/pull/283) | Process design sync |
| 5.2 | [#273](https://github.com/digitilius/editorial-lab/issues/273) | [#284](https://github.com/digitilius/editorial-lab/pull/284) | Engine client external jobs |
| 5.3 | [#274](https://github.com/digitilius/editorial-lab/issues/274) | [#285](https://github.com/digitilius/editorial-lab/pull/285) | Deploy `article-cycle.bpmn` |
| 5.4 | [#275](https://github.com/digitilius/editorial-lab/issues/275) | [#286](https://github.com/digitilius/editorial-lab/pull/286) | External worker runner |
| 5.5 | [#276](https://github.com/digitilius/editorial-lab/issues/276) | [#287](https://github.com/digitilius/editorial-lab/pull/287) | Wave enqueue / completion |
| 5.6 | [#277](https://github.com/digitilius/editorial-lab/issues/277) | [#288](https://github.com/digitilius/editorial-lab/pull/288) | `FindingGuard` |
| 5.7 | [#278](https://github.com/digitilius/editorial-lab/issues/278) | [#289](https://github.com/digitilius/editorial-lab/pull/289) | Ready, publish, override |
| 5.8 | [#279](https://github.com/digitilius/editorial-lab/issues/279) | [#290](https://github.com/digitilius/editorial-lab/pull/290) | Reject |
| 5.9 | [#280](https://github.com/digitilius/editorial-lab/issues/280) | this PR | Acceptance test and status |
| 5.10 | [#281](https://github.com/digitilius/editorial-lab/issues/281) | pending | Flowset Control image and compose |

## What was delivered

- Executable **BPMN v2** (`article-cycle.bpmn`, key `mvpArticleCycle`) with external steps `checks.enqueue` /
  `checks.expire`, user tasks for draft → review → verify → release, and terminal ends for publish and reject.
- **EngineClient** acquire/complete/fail for external jobs; correlation of `runsFinished` and reject message
  `rejectRequested` from draft.
- **External worker** (`ExternalJobRunner`) and `ChecksEnqueueHandler` creating real `CheckRun` rows per wave;
  integration tests poll the worker explicitly (shared engine container).
- **Wave completion** after all runs of a wave finish; **FindingGuard** on `close-meaning` and `ready`; editor
  **override** with reason and `state.changed` payload; **ready** / **publish**; **reject** from draft (message) and
  review (task complete).
- **Acceptance:** `Step5AcceptanceIntegrationTest` — full cycle with real enqueue and db-scheduler job drain,
  guarded transitions, override publish path, and reject scenarios (CI with Docker).
- **Test harness:** `EngineExternalJobTestDriver` exposes `pollOnce()` to process-level tests; wave-2 engine tests
  release foreign external job locks from acquired batches (same pattern as `acquireExternalJob`).

## 5.10 not delivered

**Flowset Control** (admin UI image `stasmakarov/flowset-control-community` pushed to GHCR and wired in
`deploy/compose.yaml`) is **not** in this tree. The image publish workflow cannot push to that registry with the
available token (**403**). Sub-issue **5.10** and parent **#270** remain open until it ships or is deferred in the
decisions log.

## How to verify

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step5AcceptanceIntegrationTest'
```

- Requires Docker (Testcontainers + shared Flowable image); without Docker the class is skipped, not failed.
- Full gate on the PR: `./gradlew build` in CI.
- Step 1.7 acceptance (`Step17AcceptanceIntegrationTest`) still covers submit / return / close-meaning without live
  check enqueue; Track 5 acceptance covers waves, guards, override, publish, and reject.

## Configuration flags

| Property | Role in tests / ops |
| --- | --- |
| `EDITORIAL_ENGINE_*` | Base URL, worker id, webhook secret, deploy BPMN, polling |
| `editorial.engine.polling-enabled` | Background reconcile (off in engine integration tests; explicit `reconcileArticle`) |
| `editorial.engine.worker.enabled` | External job runner (off in default `application-test`; on in `Step5AcceptanceIntegrationTest`) |
| `editorial.engine.worker.poll-interval` | Runner schedule (tests use `PT1H` and call `pollOnce()` manually) |
| `db-scheduler.enabled` | Check-block jobs (on in Step 5 acceptance; long poll interval, manual drain in tests) |
| `editorial.checks.waves.1` / `.2` | Check types per wave (acceptance: `typography` only on both waves for speed) |
| `editorial.process.wave-timeout` | Engine timer on wave wait (not shortened in acceptance) |

## Known limitations

- No **writer** branch in BPMN (Track 6).
- Engine integration and Track 5 acceptance run against the **shared container** only in CI; local runs without Docker
  skip them.
- **5.10** (Flowset Control) pending — see above.
- Step 5 acceptance does **not** use the Step 1.7 webhook relay; it drives the panel synchronously and reconciles
  explicitly (equivalent end state, weaker timing guarantees than live webhook delivery).
- Exact **count** of `state.changed` events on publish is not asserted (publish may emit additional plain transitions).

## PR checklist (implementation plan §7)

- **Plan step:** Track 5, sub-issue 5.9 ([#280](https://github.com/digitilius/editorial-lab/issues/280)).
- **Closes:** [#280](https://github.com/digitilius/editorial-lab/issues/280); parent #270 stays open for 5.10.
- **Contract / DB / BPMN:** no changes in this PR (tests and documentation only).
- **Data:** synthetic offices and articles in integration tests only.