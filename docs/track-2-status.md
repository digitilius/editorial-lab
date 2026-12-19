# Track 2: findings workspace — status and acceptance

[Russian version](track-2-status.ru.md)

Prototype parent issue [#160](https://github.com/digitilius/editorial-lab/issues/160) tracked the
findings workspace spike. Real-API integration is under [#219](https://github.com/digitilius/editorial-lab/issues/219);
that parent stays open until it is closed explicitly. Sub-issue **2.2g**
([#226](https://github.com/digitilius/editorial-lab/issues/226)) adds frontend acceptance coverage and
this status page (`Closes #226`).

## Status (2026-12-19)

Sub-issues 2.2a–2.2f are merged; **2.2g**
([#226](https://github.com/digitilius/editorial-lab/issues/226)) delivers the Track 2 acceptance test
and bilingual status docs in the current PR.

| Step | Issue | PR | Title |
| --- | --- | --- | --- |
| 2.2a | [#220](https://github.com/digitilius/editorial-lab/issues/220) | [#227](https://github.com/digitilius/editorial-lab/pull/227) | SSE `run.finished` event, query keys, and typed findings/checks API client |
| 2.2b | [#221](https://github.com/digitilius/editorial-lab/issues/221) | [#228](https://github.com/digitilius/editorial-lab/pull/228) | Wire real findings, margin layout, filters, and Work/Read mode into `ArticlePage` |
| 2.2c | [#222](https://github.com/digitilius/editorial-lab/issues/222) | [#229](https://github.com/digitilius/editorial-lab/pull/229) | Check runs panel and passport tab (full and changed-block runs) |
| 2.2d | [#223](https://github.com/digitilius/editorial-lab/issues/223) | [#230](https://github.com/digitilius/editorial-lab/pull/230) | Finding decisions UI (accept, reject, withdraw, remember, batch) |
| 2.2e | [#224](https://github.com/digitilius/editorial-lab/issues/224) | [#231](https://github.com/digitilius/editorial-lab/pull/231) | Auto-fix apply UI (single and batch, relocated-anchor confirmation) |
| 2.2f | [#225](https://github.com/digitilius/editorial-lab/issues/225) | [#232](https://github.com/digitilius/editorial-lab/pull/232) | Manual findings creation and finding discussion threads |
| 2.2g | [#226](https://github.com/digitilius/editorial-lab/issues/226) | (this PR) | Track 2 acceptance tests and bilingual status documentation |

## Implemented capabilities (Track 2 / real API)

- Live events: `run.finished` invalidates passport and findings queries ([`useLiveEvents.ts`](../frontend/src/events/useLiveEvents.ts)); covered in [`useLiveEvents.test.tsx`](../frontend/src/events/useLiveEvents.test.tsx), not in the ArticlePage-only acceptance render.
- Margin layout and filters (`FindingsFilterBar`, aligned side-by-side margin on wide viewports).
- Work / Read mode: margin cards and editor highlights only in Work.
- Checks & Passport tab: wave-1 types (`typography`, `glossary`, `style`), `full` and `changed_blocks` scope, optional self-check.
- Single and batch decisions; editor-only **remember** on reject.
- Single and batch auto-fix; **relocated** anchor confirmation before apply.
- Manual findings and threaded discussions per finding.
- Re-anchoring refresh on version commit (findings list and passport refetch).

## What the acceptance test proves

Suite `Track2Acceptance.test.tsx` (real `ArticlePage`, stateful mocked HTTP, synthetic data only):

1. **`track2FullWorkflow`** — Load draft, Work/Read toggle clears margin, Checks tab full run then changed-block run with options; passport reflects queued runs.
2. **`track2AutoFixAndDecisions`** — Exact and relocated auto-fix, reject with remember as editor, batch accept, batch auto-fix with decision POST.
3. **`track2ManualFindingAndDiscussion`** — Document-level manual finding, margin list, discussion root and reply.
4. **`track2CommitVersionAndReanchor`** — Version commit refetches findings; relocated and needs-recheck margin notes; outdated status when show-all is on.
5. **`track2ReadOnlyMode`** — `canEdit: false` hides auto-fix; create finding and discussion still work.

## How to verify

```bash
cd frontend
npm run check:headers
npm test -- src/findings/Track2Acceptance.test.tsx
npm run lint && npm run typecheck && npm test && npm run build
```

Full gate: frontend CI on the PR. Backend unchanged for 2.2g.

## Out of scope / deferred

- LLM check blocks (Track 4), full BPMN workflow (Track 5).
- Tabs «Жду других» / «Все мои» on the article workspace.
- Editor document overview / minimap.

## PR checklist (implementation plan §7)

- **Plan step:** Track 2, **2.2g** / [#226](https://github.com/digitilius/editorial-lab/issues/226).
- **Closes:** [#226](https://github.com/digitilius/editorial-lab/issues/226) only (not #160, #219).
- **Verify:** commands above.
- **Contract / DB / BPMN:** none.
- **Data:** synthetic fixtures in tests only.