# План реализации Editorial Lab для облачного агента (2026-11-03, выровнено 2026-12-07, вычитано 2026-12-08)

Для облачного агента Cursor, который разрабатывает Editorial Lab. Репозитории — `architecture/modules.md`, «Репозитории и пакеты». Только разработка: развёртывание на сервер и пилот — вне плана. Этапы продукта — `dev-plan.md`, состав модулей — `architecture/modules.md`.

## 1. Цель
Рабочий MVP по `mvp-scope.md`: редакции и вход, материал с черновиком и версиями, редактор с находками на полях, проверки волн 1–2, цикл BPMN, писатель. Первая веха — **трек 1, первый срез «принести текст, поправить, сдать редактору»** (2026-12-07, `mvp-scope.md`): вход, материал и редактор TipTap, внешний движок Flowable, `jmix-sse` и «Мои действия». Проверки, агент, LLM и уведомления в первый срез не входят.

## 2. Что лежит в репозитории
- **Контракты — источник истины для кода, живут в `editorial-lab`.** Машиночитаемые копии — в `api/`; в `docs/architecture/contracts/*.md` остаются описание и ссылка; двух копий не держим («ссылками, не зеркалом»):
  - `api/openapi.yaml`, `api/document.schema.json` (перенесены из `architecture/contracts/` на шаге 1.4.1);
  - `backend/src/main/resources/processes/first-slice.bpmn` ← `process/first-slice.bpmn` (первый срез, шаг 1.7);
  - `backend/src/main/resources/processes/mvp-article-cycle.bpmn` ← `process/mvp-article-cycle.bpmn` — только после перевода на внешний движок перед треком 5 (сейчас помечен «устарело для внешнего движка»).
- **Остальной дизайн — здесь же, в `docs/`** (с 2026-12-08, перенесён из `ase-book/service-design`; там осталась только ссылка сюда): модель (`model/entities.md`, `model/states-and-checks.md`), контракты в прозе (`architecture/contracts/*.md`), архитектура (`architecture/*.md`).
- Решения, принятые при реализации, записываются в журнал решений «Решения» в `docs/README.md` (с датой и автором); отдельной папки ADR нет. `docs/questions.md` — вопросы агента.
- Другие репозитории (не этот монорепо): `digitilius/flowable-engine` — сервис движка; `digitilius/jmix-sse` и `digitilius/jmix-notify` — общие аддоны; `digitilius-llm-connection` уже есть; рабочий календарь остаётся в Multi-reestr.
- **Зависимости ядра — по версии (решено Станиславом, 2026-12-08).** `jmix-sse` (позже `jmix-notify`) публикуется Maven-артефактом в GitHub Packages организации `digitilius`; `flowable-engine` — Docker-образом в GHCR (`ghcr.io/digitilius/flowable-engine`). Ядро зависит от фиксированных версий. Порядок работ (уточнено Станиславом, 2026-12-12): сначала скелет `flowable-engine` с публикацией образа, затем шаг 1.1. Шаг 1.1 от `jmix-sse` не зависит; аддон `jmix-sse` нужен начиная с шага 1.5 (события и SSE). Чтобы читать из GitHub Packages, Gradle нужен токен с правом `read:packages` — локально и в CI, даже если пакет публичный.
- Копии контрактов в ase-book — **ссылками, не зеркалом** (закрыто 2026-12-06, правило: `architecture/modules.md`, «Организация работ»). С 2026-12-08 проектный дизайн целиком в `docs/` этого репозитория; машиночитаемые контракты — `api/`, проза — `docs/architecture/contracts/`.

## 3. Порядок чтения для агента
1. `README.md` (журнал решений: читать снизу вверх, последнее решение главнее).
2. `mvp-scope.md`, `architecture/modules.md`.
3. Контракты: `architecture/contracts/openapi.md` → `api/openapi.yaml`; `document-schema.md` → `api/document.schema.json`; `anchor.md`; `check-block.md`; `llm-gateway.md`.
4. Модель: `model/entities.md` (атрибуты и enum), `model/erd.md`.
5. Безопасность и вход: `architecture/security-roles.md`, `architecture/frontend.md` («Вход»).
6. По треку: процесс — `architecture/processes.md`, `process/mvp-article-cycle.bpmn`, `model/states-and-checks.md`; проверки — `architecture/check-orchestration.md`; фронт — `architecture/frontend.md`, `service/screens.md`; писатель — `service/agent-writer.md`; файлы — `architecture/file-storage.md`; админка — `architecture/admin-ui.md`.
7. Не канон: `model/data-model.md`, `model/text-states.md`, `process/v1`, `process/v2` (устарели), `automation-catalog.md` (каталог идей, не задание).

## 4. Трек 1. Первый срез: «принести текст, поправить, сдать редактору» (2026-12-07)
Кликабельный сценарий из `mvp-scope.md`, «Первый срез»: Анна входит, вставляет или импортирует текст, правит в TipTap, сохраняет версию, сдаёт редактору; задача сразу появляется у Маши в «Мои действия» через `jmix-sse`; Маша принимает или возвращает. Репозитории среза: `digitilius/editorial-lab`, `digitilius/flowable-engine`, `digitilius/jmix-sse`. Вне среза: агент и LLM, проверки, `jmix-notify` и Max, дайджест и `editorial-lab-bpmsru`, календарь, приглашения, деньги и BYOK.
Шаг дробится на sub-issues, каждая sub-issue — одна PR (в своём репозитории, если шаг его касается; правило 2 в разделе 6). Шаг заканчивается тем, что можно проверить командой, запросом или кликом.

### Шаг 1.1. Каркас: Jmix 3 + compose + CI
- Jmix 3.0.x (последняя использованная — 3.0.3), Gradle, PostgreSQL 16, пакет `com.digitilius.editoriallab`. Аддоны: Authorization Server, Russian Translation. Аддоны Audit и Application Settings в скелет не вошли (решено Станиславом, 2026-12-12): подключим их на том шаге, которому они понадобятся, если такой шаг будет. Аддон BPM не подключаем: процессы исполняет внешний сервис Flowable (`digitilius/flowable-engine`) — архитектурный выбор. Generic REST не берём (`architecture/api.md`). Quartz не подключаем: очередь и расписание — db-scheduler (когда понадобится).
- `deploy/compose.yaml`: приложение, его PostgreSQL, сервис движка и его PostgreSQL (две БД); multi-stage Dockerfile, non-root. Образ движка собирается в `digitilius/flowable-engine`, поэтому шаг зависит от первой сборки того сервиса (скелет с REST-стартером и своей БД; вебхук — шаг 1.7); Образ движка берётся по фиксированной версии из GHCR (`ghcr.io/digitilius/flowable-engine:<версия>`), поэтому до шага 1.1 нужен скелет `flowable-engine` с публикацией образа (решено 2026-12-08, `review-2026-12-08.md`, вопрос 2).
- Порты на хосте в `deploy/compose.yaml` — параметры со значениями по умолчанию, все привязаны к `127.0.0.1`, переопределяются через `.env` (решено Станиславом, 2026-12-12): `EDITORIAL_APP_PORT` — приложение, 8090; `EDITORIAL_DB_PORT` — PostgreSQL приложения, 5438; `EDITORIAL_ENGINE_PORT` — `flowable-engine`, 8086. PostgreSQL движка на хост не публикуется.
- GitHub Actions: сборка Gradle + тесты; заготовки job для фронта и проверки OpenAPI.
- **Готово, когда:** `docker compose up` поднимает приложение, движок и две БД; админка Jmix открывается, вход `admin`; CI зелёный на PR; `GET /actuator/health` = UP.

### Шаг 1.2. Редакции, пользователи, членства, вход PKCE
- Сущности `EditorialOffice`, `User` (+`defaultOffice`; текущая редакция на пользователе не хранится, решено Станиславом, 2026-12-12), `Membership`, `OfficeSettings`, `Dictionary`, `DictionaryEntry`, `ArticleProfile` — атрибуты и enum по `model/entities.md` (EnumClass с id по правилу «Integer с шагом 10 / String»). Схема — только Liquibase. Без мягкого удаления (решено Станиславом, 2026-12-12; `model/entities.md`).
- Трейты, репозитории и сервисы (решено Станиславом, 2026-12-12): Created и Modified у всех семи сущностей; Versioned — как минимум у `OfficeSettings`, `Dictionary`, `DictionaryEntry`; без Soft Delete. Data Repository в Studio — для всех семи (идут через DataManager, поэтому действует row-level изоляция; пригодится для REST в 1.4). Jmix Update Service (SaveDelegate/RemoveDelegate) не используется: в Jmix 3.1.1 он `@Experimental`, а `DataManager` и Data Repository его не вызывают; инварианты `Membership` (последний редактор) обеспечивает слушатель `EntityChangedEvent<Membership>` перед коммитом, поэтому они действуют на любом пути сохранения; `MembershipService` отдаёт роль и проверку действия (решено Станиславом, 2026-12-13). Длины строк — по `model/entities.md`. Состав шага 1.2 не меняется: справочники, `ArticleProfile` и `OfficeSettings` остаются в 1.2.
- Роли Jmix `admin`, `member`, `editor`; row-level `isolation` (`architecture/security-roles.md`; `own-articles` перенесена в шаг 1.3); `MembershipService` (роль в редакции, проверка действия).
- Authorization Server: публичный клиент SPA, Authorization Code + PKCE (S256), refresh, отзыв.
- Админские экраны 1–3 (`architecture/admin-ui.md`): редакции, пользователи, членства, «Создать пользователя и членство».
- Сид первого среза: один офис, админ, автор Анна, редактор Маша.
- API: `GET/PATCH /me`, `GET/PUT /offices/{id}/settings`, справочники.
- **Готово, когда:** интеграционный тест получает токен по PKCE и вызывает `GET /me` с членствами; пользователь без членства получает 403 `NO_MEMBERSHIP` на чужую редакцию; тест изоляции: две редакции, данные одной не видны из другой; сид Анны и Маши поднимается вместе с приложением.

### Шаг 1.3. Материал, черновик, версии, blockId
- Сущности `Article` (вкл. `author`, `outline`, `source` с `writer`, `workingDraft`, `workingDraftDirty`, `draftRevision`), `TextVersion` (`document`, `plainText`, `hash`, `reason`, `authorKind`; `promptVersion` — когда появится `PromptVersion`), `Media` (FileRef, локальное хранилище), `Import`, `Export` (только сущности: загрузка и отдача картинок — `POST /media` — шаги 1.6–1.8, конвертеры — шаг 1.6). Без мягкого удаления; документы (`workingDraft`, `document`, `outline`) — `@Lob` text с JSON внутри, как `OfficeSettings.typographyRules` (решено 2026-12-13).
- `Article.number` — человекочитаемый номер в пределах редакции, уникальность `(office_id, number)`; назначается при создании через бином Jmix `Sequences` (последовательность на редакцию), только чтение, после удаления не переиспользуется (решено Станиславом, 2026-12-12; `model/entities.md`).
- Валидатор документа по `document.schema.json` (networknt; сборка копирует `api/document.schema.json` на classpath, второй копии не держим) + `BlockIdNormalizer` (`architecture/contracts/document-schema.md`: формат `b_`+nanoid(10), дубликаты — новый id второму по порядку, пустые и не по формату — выдать). Порядок: сначала нормализация `blockId`, затем проверка по схеме (решено 2026-12-13); `blockText` и `plainText` по контракту (UTF-16, `hardBreak` = `\n`, блоки через `\n\n`).
- Черновик: оптимистическая блокировка по `revision` (поле `Article.draftRevision`, растёт только при `PUT draft`; штатный `version` не годится — его двигает любая запись в `Article`), правит только `currentAssignee` (409 `NOT_ASSIGNEE` / `STALE_REVISION`); неизвестный узел — 422 `UNKNOWN_NODE`, `schemaVersion ≠ 1` — 422 `SCHEMA_VERSION`.
- `VersionService.commit` (manual / handover), неизменяемость версии, `hash` = SHA-256 канонического JSON документа, diff по блокам.
- Row-level роль `own-articles` (`architecture/security-roles.md`): отдельная роль, выдаётся всем участникам так же, как `isolation` (сид и диалог «Создать пользователя и членство» дополняются).
- REST материала, черновика и версий — в этом шаге, контроллеры вручную по `openapi.yaml`, как в шаге 1.2: `/articles` (GET/POST), `/articles/{id}` (GET/PATCH), `/articles/{id}/draft` (GET/PUT), `/articles/{id}/versions` (POST/GET), `/versions/{id}`, `/versions/{a}/diff/{b}` (решено Станиславом, 2026-12-13).
- **Готово, когда:** юнит-тесты на пример из `document-schema.md` и на правила разбиения/слияния/копии (фикстуры JSON); `PUT draft` → `POST versions` → `GET versions/{id}` возвращает тот же документ с нормализованными id и `hash`; конкурентный `PUT` со старым `revision` → 409.

### Шаг 1.4. API по `openapi.yaml` + контрактный тест
- `openapi.yaml` и `document.schema.json` переносятся в `api/` (`git mv`). Интерфейсы контроллеров генерируются из `api/openapi.yaml` (openapi-generator, `interfaceOnly`, Spring), реализуются вручную; ответы — DTO, ошибки — `application/problem+json` с `code`. Контроллеры, написанные вручную в шагах 1.2–1.3, переводятся на сгенерированные интерфейсы (решено Станиславом, 2026-12-13).
- Эндпоинты трека 1: `/me`, справочники и настройки (шаг 1.2), `/articles`, `/articles/{id}`, `/draft`, `/versions`, `/versions/{a}/diff/{b}` (шаг 1.3) — уже есть, переводятся на интерфейсы; `/articles/{id}/events`, `/offices/{id}/events` — шаг 1.5; `/media` — шаги 1.6–1.8 вместе со способом отдачи картинок. Остальные — 501 с `code`, пока трек не дошёл (в том числе `/actions`, `/articles/{id}/panel`, `/articles/{id}/actions/{action}` — их реализует шаг 1.7).
- Генератор: openapi-generator (Gradle-плагин 7.28.0, `interfaceOnly`, `useSpringBoot4`). Сборка делает из `api/openapi.yaml` производную копию для генератора (якоря YAML раскрыты, `ProseMirrorDoc` — свободный объект: генератор не разрешает `$defs` внешней `document.schema.json`); сам контракт ради генератора не правится. Сгенерированный код не коммитится, пакеты `com.digitilius.editoriallab.api.generated.api` и `.model` (решено Станиславом, 2026-12-13).
- `ArticleState`: контракт не меняется; `VERIFIED`, `AGREED`, `CORRECTED` в MVP в API не отдаются — если такое состояние дойдёт до API, явная ошибка (`IllegalStateException`, 500), без молчаливого отображения (решено Станиславом, 2026-12-13).
- Нереализованные операции — 501 с `code` = `NOT_IMPLEMENTED`; значение добавляется в `ErrorCode` контракта (согласованное изменение контракта, подзадача 1.4.6, решено Станиславом 2026-12-13).
- Контрактный тест (решено Станиславом, 2026-12-13): ответы проверяются по схемам собственным валидатором на networknt 3.x (`OpenApiResponseValidator`: код ответа, тип содержимого и тело по схеме операции; Atlassian-валидатор не подходит из-за конфликта с Jackson 3); ворота охвата — тест, что каждая операция контракта отображена в приложении под `/api/v1` и лишних нет. springdoc 3.2.0 отдаёт `/v3/api-docs`, снимок сверяется с `api/openapi.yaml` через oasdiff в CI-job `openapi` **только как отчёт** (260 расхождений в первом запуске, в основном артефакты springdoc); выравнивание, после которого oasdiff станет воротами, — подзадача #65 в шаге 1.8.
- Подзадачи (решено Станиславом, 2026-12-13): 1.4.1 перенос контрактов в `api/` и redocly lint; 1.4.2 хвосты шага 1.3 (`CurrentUserService` в ядро, отдельное исключение для `NO_MEMBERSHIP`, `ArticleState`); 1.4.3 генератор; 1.4.4 контроллеры шага 1.2; 1.4.5 контроллеры шага 1.3; 1.4.6 заглушки 501, `NOT_IMPLEMENTED`, контрактные тесты.
- **Готово, когда:** CI падает, если операция контракта не отображена в приложении или приложение отдаёт лишнюю; `npx @redocly/cli lint api/openapi.yaml` чистый; все реализованные эндпоинты покрыты тестом «запрос → ответ по схеме».

### Шаг 1.5. События и SSE (`jmix-sse`) — **сделано** (2026-12-13)
- Журнал предметных событий материала и редакции — в ядре: `Event` (только добавление; типы из `EventType`), `EventLog.append` из сервисов 1–2 (`article.created`, `version.committed`, `dictionary.changed`, `settings.changed`, …); видимость как у материала; API `GET /articles/{id}/events`, `GET /offices/{id}/events` — **1.5.1–1.5.3**.
- Живой поток в браузер — аддон `jmix-sse` 0.1.0 (`digitilius/jmix-sse`, бриф `architecture/addons/jmix-sse.md`; Maven из GitHub Packages) — **1.5.4–1.5.5**: хост публикует после коммита; `GET /api/v1/events` (`text/event-stream`), `Last-Event-ID` (окно 5 мин), heartbeat 25 с (в тесте — укороченный интервал), Bearer в `Authorization`. Фанат-аут `LISTEN`/`NOTIFY` — версия 0.2.0, вне шага.
- **Подзадачи хоста:** 1.5.1–1.5.5 закрыты; **1.5.6** — сквозные HTTP-тесты (`SseStreamE2eTest`, `SseStreamHeartbeatE2eTest`, `SseStreamTokenExpiryE2eTest`, дымовой `SseStreamSmokeTest`) и запись в `docs/README.md` / `openapi.md`.
- **Готово, когда (покрытие тестами):** аддон подключён, самодельного SSE в ядре нет — сборка с `jmix-sse`; подписка → `PATCH /articles/{id}` → `article.changed` с `id:` и `data:` по `SseEvent` — `SseStreamE2eTest.patchArticleEmitsArticleChangedOnOfficeMemberStream`; `Last-Event-ID` и порядок пропущенных — `SseStreamE2eTest.reconnectWithLastEventIdReplaysMissedEventsInOrder`; чужая редакция / чужой автор материала не получают, редактор получает — `SseStreamE2eTest.visibilityRulesFilterLiveDelivery`; heartbeat `:ping` — `SseStreamHeartbeatE2eTest`; закрытие по истечении access token и переподключение — `SseStreamTokenExpiryE2eTest`; без токена 401 — `SseStreamSmokeTest`.

### Шаг 1.6 (после 1.5). Импорт и экспорт
- Импорт docx и вставки (markdown) в схему документа; экспорт docx/md (`architecture/contracts/document-schema.md`, «Импорт и экспорт»); загрузка и отдача картинок (`/media`), отложенные с шага 1.3.
- **Решения (Станислав, 2026-12-13; журнал «Решения» в `docs/README.md`):** конвертер — Pandoc (отдельный процесс, версия ≥3.x зафиксирована, `--sandbox`, таймаут, лимиты); отдача картинок и файлов экспорта — подписанные временные ссылки HMAC от ядра вне `/api/v1`, хранилище за интерфейсом, S3 позже; контракт дополняется `GET /articles/{id}/media` и `GET /media/{id}` (отдельный PR только с контрактом); у `ArticleCreate` — необязательное `textFormat` (`plain` | `markdown`, по умолчанию `plain`); экспорт md с картинками — zip (`article.md` + `media/`), без картинок — `.md`, импорт zip не делается; импорт docx — только при создании материала.
- **Подзадачи:** 1.6.1 Pandoc в образе и CI, безопасный запуск; 1.6.2 Pandoc AST → ProseMirror; 1.6.3 ProseMirror → docx/md; 1.6.4 контракт: список медиа; 1.6.5 хранилище, подписанные ссылки, загрузка медиа; 1.6.6 эндпоинты импорта docx и создание материала из импорта; 1.6.7 вставка markdown; 1.6.8 экспорт версии; 1.6.9 приёмочные тесты на фикстурах и документация.
- **Фикстуры:** в репозитории — только синтетические docx (таблицы, картинки с подписями «Рис.», сноски, свои стили); реальные тексты — только локально, не коммитятся.
- **Готово, когда:** фикстуры docx импортируются без потери структуры (заголовки, списки, таблицы, картинки с подписями, сноски); экспорт md и обратный импорт дают тот же документ с точностью до id; картинка из документа открывается по подписанной ссылке без Bearer.

### Шаг 1.7. Внешний движок и тонкий процесс сдачи
- Сервис `digitilius/flowable-engine` (Flowable 8.0.x, своя БД, вебхуки на создание, назначение и завершение задачи) — бриф `architecture/addons/flowable-engine.md`. В ядре — тонкий REST-клиент, не аддон Jmix. Образ движка в compose — из GHCR (`ghcr.io/digitilius/flowable-engine`), версия фиксирована; вебхуки добавляются в тот же образ новой версией (решено 2026-12-08).
- BPMN первого среза — новый тонкий `process/first-slice.bpmn` (в `backend/src/main/resources/processes`, деплой в движок через REST): черновик → «сдать редактору» → Маша «принять» или «вернуть» (без волн проверок и пути писателя). Шаги людей — обычные user task; `tenantId` = редакция, права проверяет ядро. **Исполнители (решено Станиславом 2026-12-08):** ядро передаёт переменные старта `articleId` (business key), `authorId`, `officeId`; в BPMN `assignee="${authorId}"` и `candidateGroups="${officeId}:editor"` (формат «редакция:роль»), редактор берёт задачу через claim. Служебные шаги (в срезе их нет) — external worker с topic, их забирает ядро; delegateExpression, taskListener и Spring-бинов в движке нет.
- Вебхук → внутреннее событие → `jmix-sse` и проекция в «Мои действия». Опрос движка — страховка от потерянных событий.
- **Допущения среза (вычитка 2026-12-08; решений не меняют, уточнить и записать в журнал решений `docs/README.md`):**
  - Процесс стартует при создании материала (`ArticleService`), ключ `mvpArticleCycle`. BPMN среза — версия 1 этого ключа; полный цикл (трек 5) приходит новой версией, запущенные процессы доходят по старой (`architecture/modules.md`, «Версии процессов»).
  - Цепочка задач: «Черновик и самопроверка» (Анна, `WorkActionType.self_check`) → `submit` → «Приёмка и разбор смысла» (Маша, `review`) → `close-meaning` («принять») или `return` («вернуть»: версия фиксируется, задача снова у Анны). Состояния среза: `DRAFT` → `REVIEW` → `MEANING_CLOSED`; на `MEANING_CLOSED` процесс среза заканчивается. `Article.state` ядро обновляет по вебхуку.
  - В шаге появляются сущность `WorkAction` и эндпоинты `GET /actions`, `GET /articles/{id}/panel`, `POST /articles/{id}/actions/{action}` (в срезе — только `submit`, `return`, `close-meaning`). Для `submit` порядок такой: ядро фиксирует версию с передачей, затем завершает задачу на движке.
  - Как задаются исполнители в BPMN на внешнем движке — **решено 2026-12-08** (вопрос 3 вычитки, `review-2026-12-08.md`): переменные старта + `assignee` / `candidateGroups` выражениями. Вопросы брифа движка закрыты решениями 2026-12-08 (вопрос 4; `architecture/addons/flowable-engine.md`, §7): вебхук подписан HMAC-SHA256 (`X-Webhook-Signature`), REST — Basic со служебной учёткой внутри сети compose, доставка at-least-once (5 повторов, идемпотентность по `eventId`, порядок не гарантируется, при сомнении — чтение задачи через REST), история `audit`, корреляция по business key = `articleId` и имени сообщения.
- **Готово, когда:** Анна сдаёт материал (API) — у Маши появляется задача; Маша возвращает — задача снова у Анны; принимает — материал в следующем состоянии. Вебхук доходит; отказ транзакции хоста не оставляет «ложной» задачи в инбоксе.

### Шаг 1.8. Фронт первого среза
- В `frontend/`: вход PKCE, TipTap по `document-schema.md`, сохранение версии, вставка/импорт, «сдать редактору», список «Мои действия», живое появление задачи по SSE (`@microsoft/fetch-event-source`).
- Находки на полях, автоправки и остальной рабочий UI — в треке 2, после среза.
- **Готово, когда:** сценарий «Первый срез» из `mvp-scope.md` проходит руками в браузере на сиде Анны и Маши.

## 5. Следующие треки (кратко)
| Трек | Модули | Зависит от | Содержание | Старт |
|---|---|---|---|---|
| 2. Фронт | 3 | 1.8, типы из 1.4; для моков — только `openapi.yaml` | Доводим рабочий UI: находки на полях и подсветка по `anchor.md`, автоправки, полный набор экранов. Каркас входа, TipTap, «Мои действия» и SSE уже в шаге 1.8 | прототип полей на моках — сразу; доводка — после 1.8 |
| 3. Движок проверок | 4 + 5 | 1.3, 1.5 | очередь `CheckJob` в PostgreSQL (db-scheduler), воркеры, SPI `CheckBlock` (`check-block.md`), якоря и перепривязка (`anchor.md`), паспорт, решения, память; блоки волны 1 детерминированные: `typography.rules`, `glossary.dictionary`, `style.repeats`, `style.long-sentences` | после 1.3 |
| 4. LLM-шлюз | 6 | 1.2 | аддон `digitilius-llm-connection`; `LlmGateway` по `llm-gateway.md`: резолвер подключения, BYOK (`editor`), `Prompt`/`PromptVersion` с ревью и экраном в админке, JSON Schema, учёт `UsageRecord` без денег, `QuotaHook` = ALLOW, `LlmTrace`; затем блоки `style.stamps`, `requirements.coverage`, `facts.sources` | после 1.2; LLM-блоки — после треков 3 и 4 |
| 5. Процесс (полный цикл) | 8 | 1.7, 3 | На том же внешнем движке Flowable: полный `mvp-article-cycle.bpmn` (волны проверок, выверка, выпуск, override). Обвязка в ядре — тонкий клиент, обработка вебхуков, панель действий, `WorkAction` (`architecture/processes.md`). Тонкая сдача уже в шаге 1.7. Сначала `mvp-article-cycle.bpmn` (помечен «устарело для внешнего движка, переводится перед треком 5») переводится по схеме среза (решено 2026-12-08): исполнители — переменные старта `authorId`, `officeId` и выражения `assignee="${authorId}"`, `candidateGroups="${officeId}:editor"`; служебные шаги — external worker (topic) вместо `delegateExpression`; без слушателей и Spring-бинов в движке (`architecture/processes.md`) | после трека 3 (нужны прогоны) |
| 6. Писатель | 7 | 4, 5, 2 | `SourceDocument`, `ChatMessage`, `outline`, чат со стримингом `chat.delta`, предложенные правки, черновик агента → версия 1. Агент — участник редакции, получает свой user task (не внутри задачи автора); взаимозаменяемость с человеком — переназначением. Модель агента — **решено Станиславом 2026-12-08:** `MembershipRole.agent`, `User.kind` (human / agent: человек / агент), группа «редакция:agent», `WorkAction.membership` без изменений; в первый срез не входит, вносится в модель до следующего среза | последним |
| 7. Админка | 10 | по мере треков | штатный Jmix Flow UI, экраны из `admin-ui.md` вместе со своими модулями | параллельно |
| 8. Уведомления | — | 1.5, 1.7 | аддон `jmix-notify` (`digitilius/jmix-notify`, бриф `architecture/addons/jmix-notify.md`): событие → шаблон → каналы; первый канал Max. Штатный аддон Jmix Notifications не используем (архитектурный выбор). В первый срез не входит | после первого среза |

## 6. Правила для агента
1. Не придумывать сверх документов. Если в дизайне нет ответа — записать вопрос в `docs/questions.md` (вопрос, варианты, рекомендация, шаг плана) и сделать минимальный обратимый вариант, помеченный `TODO(question-N)`.
2. Шаг плана — родительский issue; перед стартом шага он дробится на sub-issues GitHub. Одна sub-issue — одна PR (полдня–день работы, ориентир до 300–400 строк), PR закрывает её через `Closes #N`; родитель закрывается, когда закрыты все sub-issues. Не смешивать шаги и рефакторинг (решено Станиславом, 2026-12-12).
3. Контракты (`api/openapi.yaml`, `api/document.schema.json`, BPMN) не менять без согласования: сначала вопрос в `docs/questions.md` и PR только с изменением контракта.
4. Схема БД — только Liquibase, без ручного DDL; enum — Jmix EnumClass с id по `model/entities.md`.
5. Никаких секретов в репозитории и логах: ключи моделей, пароли, токены — только переменные окружения / настройки сервера. Тексты материалов не логировать (`llm-gateway.md`, «Логи и приватность»).
6. Фронт ходит в API только через сгенерированный клиент.
7. Тесты обязательны для критериев «Готово, когда» каждого шага; CI зелёный до запроса ревью.
8. Деньги (цены, ₽-квоты), веб-поиск, риски через ИноМаркер, сигнал ИИ ур. 2, брифы — не делать (`README.md`, решения 2026-11-03).
9. Заголовки лицензии: каждый новый исходный файл несёт двухстрочный SPDX-заголовок (`Copyright 2026 Stanislav Makarov and contributors` + `SPDX-License-Identifier`), проверка — Spotless в Gradle (решено Станиславом, 2026-12-12; `architecture/modules.md`, «Репозитории и пакеты»). В `editorial-lab` идентификатор — `AGPL-3.0-only` (решено 2026-12-12).
10. Комментарии в коде — только на английском; сообщения коммитов, заголовки и описания PR и комментарии в issue — тоже на английском (с 2026-12-12; более ранние русские коммиты остаются как есть); документация — на двух языках (`<name>.md` английский, `<name>.ru.md` русский, обе версии в одном PR) (решено Станиславом, 2026-12-12; `architecture/modules.md`).

## 7. Что сообщать в каждом PR
- Шаг плана (например, «Трек 1, шаг 1.3»), sub-issue, которую закрывает PR (`Closes #N`), и что сделано, списком.
- Как проверить: команды, запросы, тесты.
- Отметки: «меняет OpenAPI» / «меняет document.schema.json» / «меняет BPMN» / «миграция БД» — да/нет; если да — ссылка на согласование.
- Новые вопросы в `docs/questions.md` и принятые допущения (`TODO(question-N)`).
- Что не сделано из критериев готовности и почему.

## 8. Расхождения с `dev-plan.md` (2026-11-03)
1. `dev-plan.md` — 6 последовательных этапов; здесь — параллельные треки по модулям (`architecture/modules.md`). Этапы остаются продуктовыми вехами.
2. Этап 2 `dev-plan.md` «Текст» включает редактор, импорт/экспорт и версии при передаче; здесь импорт/экспорт — шаг 1.6, тонкий редактор и сдача редактору — шаги 1.7–1.8 (первый срез), полный рабочий UI — трек 2, полный цикл процесса — трек 5.
3. Этап 3 ставит коннектор `digitilius-llm-connection` вместе с волной 1; здесь волна 1 детерминированная начинается без LLM, шлюз — отдельный трек 4, `style.stamps` — после него.
4. Этап 5 «факты и риски через веб-поиск»; по решению 2026-11-03 в MVP факты только по документам-источникам, без веб-поиска и рисков (`model/states-and-checks.md`, «Состав проверок MVP»). `dev-plan.md` поправлен при вычитке 2026-12-08.
5. Этап 6 «Деньги и пилот» (учёт в ₽, квоты, BYOK, приглашение редакторов); здесь деньги — позже, BYOK и учёт токенов — в треке 4, пилот вне плана разработки.
6. «Процесс» в `dev-plan.md` — этап 4 до волны 2; здесь тонкий процесс сдачи входит в первый срез (шаг 1.7), без ожидания проверок; полный цикл с волнами — трек 5, после трека 3. Волна 2 — LLM-блоки трека 4 и может прийти раньше полного цикла.

## 9. Оформление репозитория (2026-11-03, выровнено 2026-12-07)

Источник — правила All repos. Состав репозиториев, базовый Java-пакет и правило контрактов — уже решения (2026-12-06, `architecture/modules.md`). Остальные пункты — по-прежнему рекомендации All repos.

1. **Организация и доступ.** Организация GitHub `digitilius`. Репозиторий `editorial-lab` создан 2026-12-08 и сейчас **публичный** (лицензия AGPL-3.0); рекомендация All repos была «приватный»; **решено (Станислав, 2026-12-08):** репозиторий остаётся публичным, организационные и коммерческие условия ведутся вне публичного репозитория. Репозитории создаёт Станислав: у All repos нет прав на запись; `flowable-engine`, `jmix-sse`, `jmix-notify` ещё не созданы.
2. **Имена.** **Решено 2026-12-06:** репозиторий `digitilius/editorial-lab` (с 2026-12-08, ранее `digitilius/shliff`; см. `naming.md`), базовый Java-пакет `com.digitilius.<имя>` (`com.digitilius.editoriallab`, `com.digitilius.sse`, `com.digitilius.notify`, `com.digitilius.flowable`). Снимает рекомендацию All repos `io.github.digitilius.shliff`.
3. **Монорепо и соседние репозитории.** **Решено 2026-12-06** (`architecture/modules.md`, «Репозитории и пакеты»):
   - `digitilius/editorial-lab` — монорепо: `backend/` (Jmix 3.0.x, Gradle, тонкий клиент к внешнему движку Flowable), `frontend/` (React + TipTap), Gradle-модуль `editorial-lab-bpmsru` (граница «ядро / аддон bpms.ru» утверждена 2026-12-08, `architecture/modules.md`), BPMN-процессы, контракты (`api/openapi.yaml`, `api/document.schema.json`);
   - `digitilius/flowable-engine` — сервис движка (см. [`architecture/addons/flowable-engine.md`](architecture/addons/flowable-engine.md));
   - `digitilius/jmix-sse` и `digitilius/jmix-notify` — отдельные репозитории общих аддонов;
   - `digitilius-llm-connection` уже существует; рабочий календарь остаётся в Multi-reestr (бот Reestr);
   - `deploy/` — Dockerfile, compose (приложение, движок, две БД), скрипты развёртывания; образ движка — из GHCR `ghcr.io/digitilius/flowable-engine`, аддоны `jmix-sse` и `jmix-notify` — Maven-артефакты из GitHub Packages, версии фиксированы (решено 2026-12-08);
   - `docs/` — проектный дизайн (перенесён из `ase-book/service-design` 2026-12-08; там осталась только ссылка) и журнал решений «Решения» в `docs/README.md`, куда записываются и решения, принятые при реализации;
   - `.cursor/rules/`.
4. **Переиспользуемые рецепты.** _(рекомендация All repos, утвердить у Станислава)_
   - Docker: multi-stage, production-сборка Vaadin, non-root, git-информация через build-arg (образец — multi-reestr-helper);
   - скрипты развёртывания + systemd (образец — ferventa), IP сервера — из переменной окружения;
   - окно «О программе» / build-info: `AppVersionService` + `springBoot { buildInfo() }`;
   - переключатель темы `userMenu_themeSwitch`.
5. **README.** Назначение, архитектура, локальный запуск (compose), ссылка на дизайн. **Решено 2026-12-05:** лицензия ядра — AGPL-3.0.
6. **Ветки.** `main` защищена, только PR, squash-merge; ветки `feature/…`, `fix/…`; Conventional Commits. _(рекомендация All repos, утвердить у Станислава)_
7. **Шаблон PR.** Что сделано; связанная задача или шаг плана; как проверить; отметки «меняет OpenAPI» и «миграция БД». _(рекомендация All repos, утвердить у Станислава)_
8. **GitHub Actions.** Backend — сборка Gradle и тесты; frontend — lint и build; проверка «OpenAPI ↔ сгенерированный код»; Docker-образ по тегу. _(рекомендация All repos, утвердить у Станислава)_
9. **`.cursor/rules`.** OpenAPI-first; конвенции Jmix 3, схема БД только через Liquibase, без ручного DDL; BPMN — в `backend/src/main/resources/processes`; никаких секретов в репозитории; фронт ходит в API только через сгенерированный клиент. _(рекомендация All repos, утвердить у Станислава)_
10. **Topics.** `jmix`, `flowable`, `bpm`, `react`, `tiptap`, `digitilius`. _(рекомендация All repos, утвердить у Станислава)_

**Контракты.** Главная копия каждого контракта живёт в репозитории-реализаторе (`openapi.yaml` и `document.schema.json` — в `api/` репозитория `digitilius/editorial-lab`, интерфейс аддона — в репо аддона, формат вебхука — в `flowable-engine`). В `docs/` — проза, ссылки и обоснование (с 2026-12-08 дизайн живёт в этом репозитории). Меняет только архитектор, отдельным PR и с записью решения (закрыто 2026-12-06, `architecture/modules.md`, «Организация работ»).
