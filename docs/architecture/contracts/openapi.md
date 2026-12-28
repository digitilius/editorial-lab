# Контракт 5. OpenAPI (2026-11-03)

Главная копия машиночитаемых контрактов — в каталоге [`api/`](../../../api/) репозитория `digitilius/editorial-lab`: [`openapi.yaml`](../../../api/openapi.yaml), [`document.schema.json`](../../../api/document.schema.json). Здесь — описание и ссылка; второй копии не держим (решения 2026-12-06 и 2026-12-08; перенос в `api/` — шаг 1.4.1).

Статус: 2026-11-03, контракт принят (все 10 решений ниже). `info.version` остаётся `1.0.0-draft` до сквозного теста (см. «Версионирование»).

Файлы: [`api/openapi.yaml`](../../../api/openapi.yaml) (OpenAPI 3.1, все MVP-эндпоинты `../api.md`), [`api/document.schema.json`](../../../api/document.schema.json) (JSON Schema 2020-12 документа ProseMirror, `document-schema.md`). `openapi.yaml` ссылается на `document.schema.json` из `ProseMirrorDoc`.

## Что внутри
- 41 путь: я, материалы и «Мои действия», импорт, панель действий, черновик и версии, медиа, экспорт, писатель (источники, план, чат, отмена ответа агента, предложенные правки, черновик агента), прогоны и паспорт, находки и решения, обсуждения, настройки, справочники, память, BYOK, расход, лог событий, SSE `GET /events`.
- Безопасность: `oauth2` Authorization Code + PKCE (Jmix Authorization Server, `/oauth2/authorize`, `/oauth2/token`).
- Ошибки: `application/problem+json` (RFC 9457) со стабильным `code` (`ErrorCode`) и `blockers` для 422 `TRANSITION_BLOCKED`.
- DTO: `Article`, `Draft` (`revision` + `doc`), `TextVersion`, `Finding` (якоря 0..N по `anchor.md`), `CheckRun` (отчёт по блокам из `check-block.md`), `ChatMessage`, `SourceDocument`, `Outline`, `UsageRecord` (поля из `llm-gateway.md`, `costRub` = null), `Event`, `SseEvent`.
- SSE: `GET /api/v1/events` — `text/event-stream`, реализован аддоном **jmix-sse** (контракт по-прежнему описывает путь как `/events` относительно сервера API). Кадры: необязательный комментарий `:connected` при открытии; heartbeat-комментарий `:ping` каждые 25 с (свойство аддона `jmix.sse.heartbeat-interval`); события с полями `event:` (тип из контракта), `data:` — JSON по схеме `SseEvent`, `id:` — монотонный идентификатор журнала аддона. Клиент переподключается с заголовком `Last-Event-ID` = последний полученный `id:`; аддон повторяет пропущенные видимые события в порядке `id` в окне **5 минут**, уже доставленный `id` не дублируется; старше окна — догрузка через REST-ленты событий. Поток закрывается сервером в момент `expiresAt` access token (SPI хоста читает срок из authorization store); после нового токена клиент снова открывает поток с `Last-Event-ID`. Авторизация — заголовок `Authorization: Bearer`, без токена — 401 problem+json. Операция `streamEvents` исключена из производной копии контракта для генератора интерфейсов (контракт `openapi.yaml` не меняется).

## Как пользоваться
- Проверка: `npx @redocly/cli lint api/openapi.yaml` (2026-11-03: валидно, 1 предупреждение — `SseEvent` используется только из расширения `x-sse-data-schema`).
- 501: нереализованные операции отвечают `application/problem+json` с `code` = `NOT_IMPLEMENTED` (переиспользуемый ответ `components.responses.NotImplemented`, шаг 1.4.6).
- Пример из `document-schema.md` проходит `document.schema.json` (jsonschema, Draft 2020-12).
- Фронт: типы генерируются `openapi-typescript` → `src/api/schema.d.ts`, клиент — `openapi-fetch` поверх TanStack Query; генерация в CI, ручные правки типов запрещены. Тип документа — из `document.schema.json` (`json-schema-to-typescript`).
- SSE на фронте — `@microsoft/fetch-event-source` (нужен заголовок `Authorization`; штатный `EventSource` его не шлёт).
- Ядро: контроллеры Spring MVC пишутся по контракту (contract-first); тест сверяет `/v3/api-docs` springdoc с `openapi.yaml` (openapi-diff) — расхождение роняет сборку.

## Версионирование
- Путь `/api/v1` — мажорная версия; ломающие изменения → `/api/v2`, старая живёт до перехода фронта (фронт и ядро выкатываются вместе, поэтому окно короткое).
- `info.version` — semver контракта: minor — новые поля и эндпоинты (клиент обязан игнорировать неизвестные поля), patch — описания.
- Версия схемы документа — отдельно, `doc.attrs.schemaVersion` (`document-schema.md`); несовместимая версия → 422 `SCHEMA_VERSION`.
- Сейчас `1.0.0-draft`; `1.0.0` — когда фронт и ядро сгенерированы и прошли сквозной тест.

## Решения (2026-11-03, рекомендации приняты)
1. Источник истины API → **решено:** `openapi.yaml` (contract-first), springdoc только для сверки.
2. Формат ошибок → **решено:** RFC 9457 problem+json со своим `code`.
3. Авторизация SSE → **решено:** fetch-стрим с Bearer, не токен в query.
4. Повтор SSE → **решено:** `Last-Event-ID`, буфер 5 мин; дальше — перечитать данные REST.
5. Пагинация → **решено:** `page`/`size` (до 200) для материалов и событий, остальное — списком.
6. Даты → **решено:** ISO 8601 UTC, фронт показывает в поясе пользователя.
7. Override перехода → **решено:** `override: true` + `reason` в `POST /articles/{id}/actions/{action}`, только editor.
8. Квота в `GET /offices/{id}/usage` → **решено:** `quota: null` до решения по деньгам.
9. Ответ агента на `POST /chat` и `/writer/draft` → **решено:** 202, результат по SSE.
10. Генерация типов фронта → **решено:** `openapi-typescript` + `openapi-fetch`.

## Расхождения с `../api.md`, исправлены 2026-11-03
1. `DELETE /offices/{id}/memory` → `DELETE /offices/{id}/memory/{m}` (удаляется одна запись).
2. Справочники расписаны явно: `/offices/{id}/dictionaries[/{d}]` и `/{d}/entries[/{e}]`.
3. Действия панели: тело `reason`, `override` (override с причиной принят в процессе MVP).
4. `POST /articles`: поле `source` (`upload` / `paste` / `writer`).
5. Расход: только токены, квота — null (деньги позже).
6. Ошибки: добавлены 429 (`QUOTA_EXCEEDED`, `RATE_LIMITED`) и коды 422 (`UNKNOWN_NODE`, `SCHEMA_VERSION`, `NO_APPROVED_PROMPT`, `BYOK_KEY_FAILED`).
7. SSE: авторизация заголовком, `Last-Event-ID`, heartbeat.
8. `PATCH /me`: `currentOffice` (переключатель редакции из `entities.md`). **2026-12-12:** `currentOffice` переименован в `defaultOffice` — редакция, открываемая по умолчанию после входа; текущая редакция на пользователе не хранится и передаётся путём `/offices/{id}/…` (решено Станиславом). В `openapi.yaml` поле переименовано.

## Целевой контракт трека 9 (2026-12-25, шаг 9.0)

**Шаг 9.2 (#405):** в [`api/openapi.yaml`](../../../api/openapi.yaml) слиты полиморфный `WorkAction` (`subjectType`, `subjectId`, `subjectTitle`, `office`; без `article`) и query `subjectType` у `GET /actions`; в `WorkActionType` добавлены `digest_select`, `proofread`, `glossary_review`. Остальные пути track‑9 — в последующих подзадачах.

Файл [`api/track-9/openapi-track-9.yaml`](../../../api/track-9/openapi-track-9.yaml) по-прежнему описывает полный целевой контракт bpms.ru; он **не** проверяется job oasdiff/springdoc в CI 9.0. Описание — [`track-9-contracts.md`](../track-9-contracts.md).

## Изменения
- 2026-12-28, трек 10.4 (#441): `GET /me` — `onboarding`, в `OfficeRef` членства — `workMode`, `demoArticleId`; `PATCH /me/onboarding`; `PATCH /offices/{id}/work-mode`.
- 2026-12-13, шаг 1.6.4: добавлены `GET /articles/{id}/media` (картинки материала) и `GET /media/{id}` (одна картинка). Обе отдают `Media` со свежей подписанной ссылкой `url`: ссылка живёт ограниченно, и после импорта или перезагрузки страницы её нужно перевыпустить (решение Станислава 2026-12-13). Сами файлы ядро отдаёт по подписанной HMAC-ссылке вне `/api/v1`, в контракт этот путь не входит. До реализации (шаг 1.6.5) операции отвечают 501 `NOT_IMPLEMENTED`.
- 2026-12-13, шаг 1.6.7: в `ArticleCreate` добавлено необязательное поле `textFormat` (`plain` | `markdown`, по умолчанию `plain`). Без поля вставленный текст остаётся плоским, как раньше; `markdown` разбирается Pandoc (gfm) тем же отображением, что и импорт docx, картинки из вставки отбрасываются, подпись остаётся абзацем (решение Станислава 2026-12-13).
- 2026-12-16, #158: в `TextVersionSummary` добавлены необязательные nullable-поля `handoverFrom` и `handoverTo` (`MemberRef` или `null`). Они показывают направление передачи материала; для версий не при передаче оба поля равны `null` (вариант (а), согласован Станиславом).
- 2026-12-21, трек 6.0 (#311): `POST /articles/{id}/chat/cancel` (отмена текущего ответа агента, частичный текст с `interrupted=true`); в `WorkActionType` — `write`; в `PanelAction` — `take-over` («напишу сам», перехват задачи агента).
- 2026-12-26, шаг 9.10 (#413): в `Article` — необязательное read-only `translationMode` (`full` | `summary` | null, только материалы-переводы); в `SourceDocument` — необязательное `text` (полный сохранённый текст; для url — извлечённый оригинал). Поле `textPreview` без изменений.
- 2026-12-26, шаг 9.12 (#415): `GET /glossary-entries/{entryId}` (`getGlossaryEntry`) — `GlossaryEntryDetail` (`entry`, `officeId`, `dictionaryId`, `actionPanel`, необязательное `directDecisionAllowed`) для карточки решения по термину; 404 при отсутствии термина или членства в редакции термина.
- 2026-12-26, шаг 9.13 (#416): `GET|PUT /articles/{id}/publication` (`ArticlePublication`); `GET /articles/{id}/release-gate` (`ReleaseGate` — чек-лист `ReleaseGateChecklist`, предпросмотр `ReleaseGatePreview`, счётчик обязательных находок). Статусы чек-листа: `passed` | `blocking`.
