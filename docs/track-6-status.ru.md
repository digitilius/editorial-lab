# Трек 6: агент-писатель — статус и приёмка

[English version](track-6-status.md)

Родительская задача [#310](https://github.com/digitilius/editorial-lab/issues/310) — MVP-путь писателя: версия 1 от
агента, дальше цикл ведёт человек-редактор. Подзадачи **6.0–6.21** влиты; подзадача **6.22**
([#333](https://github.com/digitilius/editorial-lab/issues/333)) добавляет эту страницу (`Closes #333`). Трек 6 завершён
после слияния **6.22**; родитель **#310** ревьюер закрывает отдельно (комментарий-сводка на родителе), без `Closes #310`
в этом PR.

## Статус (2026-12-22)

| Шаг | Задача | PR | Кратко |
| --- | --- | --- | --- |
| 6.0 | [#311](https://github.com/digitilius/editorial-lab/issues/311) | [#334](https://github.com/digitilius/editorial-lab/pull/334) | BPMN v3, ветка писателя и additive OpenAPI |
| 6.1 | [#312](https://github.com/digitilius/editorial-lab/issues/312) | [#335](https://github.com/digitilius/editorial-lab/pull/335) | Сущности SourceDocument и ChatMessage |
| 6.2 | [#313](https://github.com/digitilius/editorial-lab/issues/313) | [#336](https://github.com/digitilius/editorial-lab/pull/336) | Системный агент и членство author |
| 6.3 | [#314](https://github.com/digitilius/editorial-lab/issues/314) | [#337](https://github.com/digitilius/editorial-lab/pull/337) | API источников: список, заметка/расшифровка |
| 6.4 | [#315](https://github.com/digitilius/editorial-lab/issues/315) | [#338](https://github.com/digitilius/editorial-lab/pull/338) | Файловые источники txt, md, docx |
| 6.5 | [#316](https://github.com/digitilius/editorial-lab/issues/316) | [#339](https://github.com/digitilius/editorial-lab/pull/339) | URL-источники с защитой от SSRF |
| 6.6 | [#317](https://github.com/digitilius/editorial-lab/issues/317) | [#340](https://github.com/digitilius/editorial-lab/pull/340) | SourceDocTextProvider и facts.sources |
| 6.7 | [#318](https://github.com/digitilius/editorial-lab/issues/318) | [#341](https://github.com/digitilius/editorial-lab/pull/341) | writerMode при старте и проекция tWriter |
| 6.8 | [#319](https://github.com/digitilius/editorial-lab/issues/319) | [#342](https://github.com/digitilius/editorial-lab/pull/342) | take-over и панель ASSIGNMENT |
| 6.9 | [#320](https://github.com/digitilius/editorial-lab/issues/320) | [#343](https://github.com/digitilius/editorial-lab/pull/343) | Промпты писателя в сидере платформы |
| 6.10 | [#321](https://github.com/digitilius/editorial-lab/issues/321) | [#344](https://github.com/digitilius/editorial-lab/pull/344) | API outline GET/PUT с ревизией |
| 6.11 | [#322](https://github.com/digitilius/editorial-lab/issues/322) | [#345](https://github.com/digitilius/editorial-lab/pull/345) | Чат: streaming chat.delta и cancel |
| 6.12 | [#323](https://github.com/digitilius/editorial-lab/issues/323) | [#346](https://github.com/digitilius/editorial-lab/pull/346) | proposedChange и decideProposal |
| 6.13 | [#324](https://github.com/digitilius/editorial-lab/issues/324) | [#347](https://github.com/digitilius/editorial-lab/pull/347) | Исправление находок из чата (findingRefs) |
| 6.14 | [#325](https://github.com/digitilius/editorial-lab/issues/325) | [#348](https://github.com/digitilius/editorial-lab/pull/348) | Черновик писателя, destamp, версия 1 |
| 6.15 | [#326](https://github.com/digitilius/editorial-lab/issues/326) | [#349](https://github.com/digitilius/editorial-lab/pull/349) | Режим писателя и layout ASSIGNMENT |
| 6.16 | [#327](https://github.com/digitilius/editorial-lab/issues/327) | [#350](https://github.com/digitilius/editorial-lab/pull/350) | Панель источников во фронте |
| 6.17 | [#328](https://github.com/digitilius/editorial-lab/issues/328) | [#351](https://github.com/digitilius/editorial-lab/pull/351) | Редактор outline во фронте |
| 6.18 | [#329](https://github.com/digitilius/editorial-lab/issues/329) | [#352](https://github.com/digitilius/editorial-lab/pull/352) | Панель стримингового чата |
| 6.19 | [#330](https://github.com/digitilius/editorial-lab/issues/330) | [#353](https://github.com/digitilius/editorial-lab/pull/353) | Предложенные правки и fix findings |
| 6.20 | [#331](https://github.com/digitilius/editorial-lab/issues/331) | [#354](https://github.com/digitilius/editorial-lab/pull/354) | Кнопка черновика агента и бейдж версии 1 |
| 6.21 | [#332](https://github.com/digitilius/editorial-lab/issues/332) | [#355](https://github.com/digitilius/editorial-lab/pull/355) | Сквозной приёмочный тест писателя |
| 6.22 | [#333](https://github.com/digitilius/editorial-lab/issues/333) | этот PR | Документация и статус трека 6 |

## Принятые решения (Станислав, 2026-12-21)

Сжато по родителю [#310](https://github.com/digitilius/editorial-lab/issues/310); шаг **6.0** также в
[журнале «Решения»](README.md#решения).

- **D1** — BPMN v3: `gwWriter` / `writerMode` → `tWriter` (ASSIGNMENT, `write`) или по умолчанию → `tDraft`;
  переменные старта `writerMode`, `writerId`; ядро завершает `tWriter` после версии 1 или по `take-over`; экземпляры v2
  остаются на старом деплое. Additive OpenAPI только в 6.0: `POST …/chat/cancel`, `WorkActionType.write`,
  `PanelAction.take-over`.
- **D2** — Один системный `User` (`kind=agent`, без входа) и одно членство `author` на редакцию; идемпотентно при первом
  материале писателя и в сиде; `MembershipRole.agent` нет.
- **D3** — Источники: заметка, расшифровка, txt/md/docx (Pandoc), URL (серверная загрузка, SSRF-safe, http/https
  публичные IP, 2 МБ, jsoup); PDF позже; текст в БД, файлы в `ContentStorage`.
- **D4** — Цепочка: outline в чате → один проход draft → один проход destamp → версия 1 (`authorKind=agent`, `model`,
  `promptVersion`); многокруговая самопроверка и обучение на правках — **6.x**.
- **D5** — Агент шлёт `proposedChange` после стрима (сервер проверяет якоря); фронт применяет в TipTap через автофикс;
  `decideProposal(accept)` только помечает сообщение; сервер рабочий черновик не меняет.

## Что сделано

1. **Процесс** — деплой BPMN v3 (`article-cycle.bpmn`), ветка писателя, `take-over`, правила завершения в
   `WriterTaskService`; зеркало в [`docs/architecture/processes.md`](architecture/processes.md).
2. **Идентичность** — `AgentIdentityService`, сид и ленивое членство агента в редакции (`author`).
3. **Источники** — `SourceDocument`, виды, политика URL (`editorial.sources.url.*` в `application.properties`), файлы через
   Pandoc.
4. **Чат** — SSE-стриминг, отмена, outline в `Article.outline`, лимиты истории (`editorial.chat.*`).
5. **Черновик писателя** — `POST …/writer/draft` (async job), промпты `writer.draft` / destamp, версия 1 и завершение
   `tWriter` → DRAFT.
6. **Предложения** — структурный `proposedChange`, применение на клиенте, accept = только метаданные (D5).
7. **Фронт** — панель «Писатель» в ASSIGNMENT/DRAFT, опрос job черновика (`useWriterDraftJob`, таймаут 3 мин по умолчанию),
   тексты `ChatProposalBlock` для ASSIGNMENT.
8. **Интеграция с проверками** — `SourceDocTextProvider` питает `facts.sources` (закрывает стык трека 4 «пусто до трека 6»).
9. **Приёмка** — `Step6AcceptanceIntegrationTest` (6.21, PR #355).

### Отложено (6.x)

Многокруговая самопроверка писателя, обучение на правках редактора, PDF-источники.

## Приёмка

MVP писателя принят, если материал писателя, созданный через API, получает заметку `SourceDocument`, ведёт стриминговый
чат (SSE) для согласования outline, вызывает `POST /articles/{id}/writer/draft`, получает версию 1 от агента, переходит в
**DRAFT** с активным `tDraft` и завершённым `tWriter`, делает **submit**, запускает волну 1 (`typography`, `glossary`,
`facts`) с `facts.sources` по реальному тексту источника и доходит до состояния приёмки. В CI — Docker и Testcontainers; без
Docker класс приёмки пропускается.

- `com.digitilius.editoriallab.process.Step6AcceptanceIntegrationTest` — см. Javadoc класса.
- `@TestPropertySource` задаёт `editorial.checks.waves.1=typography,glossary,facts` и
  `editorial-lab.checks.facts.sources.enabled=true` для пути facts.

## Как проверить

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step6AcceptanceIntegrationTest'
```

- Нужен Docker для прогона без skip; полный gate в PR — `./gradlew build` в CI.
- Приёмка трека 5 (`Step5AcceptanceIntegrationTest`) по-прежнему актуальна; трек 6 её не заменяет.
- Опциональный ручной смоук: compose по [deploy/README.ru.md](../deploy/README.ru.md), материал писателя, путь UI
  «Писатель».

## Флаги конфигурации

| Свойство | Роль в тестах / эксплуатации |
| --- | --- |
| `editorial.engine.worker.enabled` | Воркер external jobs (вкл. в `Step6AcceptanceIntegrationTest`; в тестах `pollOnce()`) |
| `editorial.engine.worker.poll-interval` | Расписание воркера (в приёмке `PT1H`, явный poll) |
| `db-scheduler.enabled` | Задания check-block (в приёмке вкл.; длинный интервал, ручной drain) |
| `editorial-lab.checks.facts.sources.enabled` | Включает LLM-блок `facts.sources` (в приёмке вкл.) |
| `editorial.sources.url.*` | Лимиты SSRF-safe загрузки URL для источников |
| `editorial.chat.history.max-messages` / `.max-chars` | Окно контекста чата писателя |

Списки проверок на волну (`editorial.checks.waves.*`) задаются профилем теста; приёмка трека 6 переопределяет волну 1 через
`@TestPropertySource`.

## Известные ограничения

- Нет синхронного **429** preflight квоты в `POST /writer/draft`; ошибки квоты шлюза в async job роняют задание.
- Состояние **ожидания** job черновика не сохраняется при перезагрузке страницы; повторный клик даёт **409** «уже выполняется»
  и возобновляет ожидание.
- При **провале** job черновика SSE-события нет; UI опирается на polling и таймаут **3 минуты**.
- Предложение с **устаревшим якорем** нельзя принять (отклонить можно); в состоянии ASSIGNMENT показывается
  «Правку можно применить в редакторе текста».
- **Источники** и **outline** на панели «Писатель» в состоянии черновика остаются редактируемыми.

**Отложено (6.x):** многокруговая самопроверка писателя, обучение на правках, PDF-источники.

`Step6AcceptanceIntegrationTest` выполняется в CI только с Docker (локально без Docker пропускается).

## Чеклист PR (план реализации §7)

- **Шаг плана:** трек 6, подзадача 6.22 ([#333](https://github.com/digitilius/editorial-lab/issues/333)).
- **Closes:** только [#333](https://github.com/digitilius/editorial-lab/issues/333) (родитель **#310** закрывает ревьюер после слияния).
- **Контракт / БД / BPMN:** без изменений.
- **Проверка:** прочитать страницы статуса (EN/RU); кликабельность ссылок; `Step6AcceptanceIntegrationTest` в CI без изменений.
- **Отметка:** только документация; двуязычная пара в одном PR.