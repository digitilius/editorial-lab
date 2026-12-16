# Step 1.8: first-slice frontend, status and check

[Русская версия](step-1.8-status.ru.md)

Step 1.8 ([#8](https://github.com/digitilius/editorial-lab/issues/8)) builds the frontend of the
"First slice" from [`mvp-scope.md`](mvp-scope.md): Anna brings a text, edits it and submits it to the
editor Masha, who returns or accepts it. This page records the status of the step, the checklist of
the manual check on the compose stack (1.8.8.2, #153) and the known open items.

## Status (2026-12-16)

All sub-issues of step 1.8 have pull requests. They are stacked: each PR targets the branch of the
previous one, and none is merged into `main` yet, except 1.8.1 and 1.8.2.

| Step | Issue | Pull requests | State |
| --- | --- | --- | --- |
| 1.8.1 Skeleton, generated client, CI | #107 | #115 | merged |
| 1.8.2 PKCE login and in-memory session | #108 | #116 | merged |
| 1.8.3 "My actions", articles list, live SSE | #109 | #117 | open, based on `main` |
| 1.8.4 Create an article: paste or docx | #110 | #118 | open, based on `main` |
| 1.8.5 TipTap editor by the document schema | #111 | #127, #128, #129, #130, #133, #134, #138, #139, #140, #141 | open, stacked on #118 |
| 1.8.6 Autosave, versions and diff | #112 | #145, #146, #149 | open, stacked |
| 1.8.7 Card header and action panel | #113 | #150, #151 | open, stacked |
| 1.8.8 SPA in compose, check, docs | #114 | #154 (1.8.8.1), this PR (1.8.8.2) | open, stacked |

What works in the stack up to #154:

- Sign-in through the Jmix Authorization Server with PKCE; tokens live in memory only.
- Creating an article from pasted text (plain or markdown) or a docx import.
- The article card opens the working draft in the TipTap editor, which follows
  `api/document.schema.json`: contract nodes and marks, figures and images from signed media URLs,
  footnotes, tables, stable `blockId`s, client-side paste of plain text, HTML and markdown, and a
  formatting toolbar. Non-assignees see the text read-only.
- Autosave of the draft with the `revision` check and conflict handling; committing a version, the
  versions list, opening a version read-only and comparing two versions block by block.
- The card header from `GET /articles/{id}/panel` and the panel actions `submit`, `return` and
  `close-meaning`, with messages for 409, 403, 422 and 503.
- The compose stack serves the built SPA on <http://localhost:3000> and proxies `/api`, `/oauth2`,
  `/.well-known`, `/as-login` and `/aslogin/` to the core on the same origin (see
  [deploy/README.md](../deploy/README.md)).

Not in this stack: the "My actions" list, the articles list and live SSE updates from 1.8.3 (#117,
PR #117), which is based on `main` and not yet merged into the stack. The home page therefore still
shows the "My actions" placeholder.

## Manual check of the first slice

Checked on 2026-12-16 on the branch `feat/1.8.8.1-compose-web` (#154): the stack was built with
`docker compose up -d --build` in `deploy/`, then checked with curl through the API and with a
headless Chrome driven by Playwright. The scenario passed end to end in both runs. All data was
synthetic.

### Prepare

1. In `deploy/`: `cp .env.example .env` (once), export `GPR_USER` and `GPR_TOKEN` as described in
   [deploy/README.md](../deploy/README.md), then `docker compose up -d --build --wait`.
2. All services (`web`, `app`, `app-db`, `engine`, `engine-db`) are healthy:
   `docker compose ps`.
3. <http://localhost:3000> serves the SPA. Use `localhost`, not `127.0.0.1`, because the SPA
   redirect URIs are registered for `localhost`.

### Checklist

| # | Step | Expected | Result 2026-12-16 |
| --- | --- | --- | --- |
| 1 | Open <http://localhost:3000> | Redirect to the Authorization Server login page `/as-login`; the page is styled (its stylesheets under `/aslogin/` load through nginx) | passed after the fix in #154 |
| 2 | Sign in as `anna` | Back in the SPA, the header shows Anna and her office | passed |
| 3 | "Новый материал": paste text and create | The article card opens with the text in the editor | passed |
| 4 | Edit the text | "Сохранение…" then "Сохранено в HH:MM"; after a reload the edit is still there | passed |
| 5 | "Зафиксировать версию" with a comment | "Версия 1 зафиксирована"; the version appears in the "Версии" tab | passed |
| 6 | Anna: "Сдать редактору" with a comment | "Действие выполнено"; state "На проверке"; Anna's editor becomes read-only | passed |
| 7 | The task goes to the editor | `GET /api/v1/actions` as Masha lists a `review` task for the article | passed through the API (the "My actions" page is a placeholder until #117) |
| 8 | Sign in as `masha`, open the article | The panel offers "Смысл закрыт" and "Вернуть автору"; the text is read-only | passed |
| 9 | Masha: "Вернуть автору" with a comment | State "Черновик"; the article is back with Anna | passed |
| 10 | Anna reloads the card | "Сдать редактору" is available and the editor is editable again | passed |
| 11 | Anna submits again; Masha clicks "Смысл закрыт" | State "Смысл закрыт" | passed |
| 12 | "Версии" tab, "Сравнить" | The versions are listed; the block diff of two versions is shown | passed |
| 13 | Live updates | `GET /api/v1/events` streams `text/event-stream` through nginx | passed through curl; live UI updates come with #117 |

Images in articles were covered by component tests (#139), not by this run: the pasted text had no
images.

## Known open items

- **Two "при передаче" versions after a return.** Already right after Masha returns the article,
  the versions list shows two handover versions (`reason: handover`) by Masha with the same comment
  and the same hash; a later accept adds none. They are two different handovers, not a duplicate:
  the database shows version 2 as author → editor and version 3 as editor → author. The review task
  is a candidate-group task (`tReview` in `backend/src/main/resources/processes/first-slice.bpmn`,
  `candidateGroups=${officeId}:editor`) with no assignee, so the editor takes it only when acting.
  In `ArticleActionService.perform` (`backend/src/main/java/com/digitilius/editoriallab/process/ArticleActionService.java`,
  lines 130–140) a return from an unclaimed review first claims the task and records the handover
  "author → editor" (`recordHandoverToEditor`, lines 133–135 and 180–193), then completes the task
  and records the handover "editor → author" (`recordHandoverToAuthor`, lines 138–140 and 196–199).
  Both get the return comment. Accepting without a return records only "author → editor". The API
  (`TextVersionSummary`) does not expose `handoverFrom`/`handoverTo`, so the list shows both as
  "при передаче" by Masha. The cause is in the backend; the frontend only lists the versions.
  Proposed backend fixes, for Stanislav to choose: (a) expose `handoverFrom`/`handoverTo` in
  `TextVersionSummary` (contract change) and show "Анна → Маша" / "Маша → Анна" in the list; or
  (b) on a return, do not put the return comment on the "author → editor" version, and record that
  handover only once per review. No backend, BPMN or contract change was made.
- **"My actions" placeholder until #117.** The home page shows "Мои действия появятся здесь". The
  list, the articles list and live SSE updates come with 1.8.3 (#117), which also refreshes the
  card panel on `article.changed`.
- Smaller notes from the earlier PRs are listed in their descriptions, for example lazy-loading the
  editor bundle on the article card.

## Decisions after the check (2026-12-16)

- **Adjacent text nodes with identical marks** are merged, so the saved JSON is canonical.
  `toDocument` merges them (#157).
- **`colspan`/`rowspan` = 1** written by the backend reader are dropped on save: `toDocument`
  omits default span values, covered by tests (#157).
- **Link autolink is on:** typed URLs become links, and a URL pasted over selected text links it.
  Automatic links are limited to http, https and mailto (#157).
- **Empty text in a `codeBlock`** (`{ "type": "text", "text": "" }`) stays rejected, as for any
  text node (`minLength: 1` in `api/document.schema.json`); an empty `codeBlock` without content is
  valid. Covered by tests (#157).

## Questions for the testing stage

- **"Исполнитель не назначен" in review.** While the article is in review, the card header shows
  "Исполнитель не назначен", although the review task is with Masha: the panel returns no
  `assignee` in this state, because the review task is a candidate-group task until an editor acts.
  Deferred by Stanislav (2026-12-16).
