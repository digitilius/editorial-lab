# Сущности: атрибуты и связи (2026-10-16)

Сводит решения из `data-model.md`, `erd.md`, `../architecture/*`, `../mvp-scope.md`. Общие поля у всех сущностей (Jmix): `id` (UUID), `version`, `createdBy/At`, `lastModifiedBy/At`. **Удаление (решено Станиславом, 2026-12-12):** мягкого удаления (soft delete) у сущностей шага 1.2 (`EditorialOffice`, `User`, `Membership`, `OfficeSettings`, `Dictionary`, `DictionaryEntry`, `ArticleProfile`) нет. Где важна история, хватает статуса: у редакции — `EditorialOfficeStatus` (`ACTIVE` / `SUSPENDED`), у пользователя — штатный флаг `active` Jmix. `Membership`, `Dictionary`, `DictionaryEntry` удаляются физически. Причины: мягкое удаление в Jmix требует частичных уникальных индексов в Liquibase (логин, slug редакции); каждый запрос REST и каждая проверка изоляции должны учитывать `deletedDate`; удалённые записи тянутся за связями. У `Article` и сущностей шага 1.3 мягкого удаления тоже нет (решено 2026-12-13): удаления материала нет ни в API, ни в срезе; архив — позже, через состояние. **Человекочитаемые номера (решено Станиславом, 2026-12-12):** первичный ключ везде остаётся UUID. Читаемый номер `number` (Long) добавляется только сущностям, на которые люди ссылаются устно или в тексте; у сущностей шага 1.2 его нет (у редакции есть slug, у пользователя — логин, на членства и записи справочников не ссылаются). Первая такая сущность — `Article` (шаг 1.3), см. там. **Трейты Jmix (решено Станиславом, 2026-12-12):** у всех семи сущностей шага 1.2 — Created и Modified (работают без аддона Audit); Versioned (оптимистическая блокировка, поле `version`) — как минимум у `OfficeSettings`, `Dictionary`, `DictionaryEntry`, которые правятся через PUT/PATCH. Трейта Soft Delete нет. **Длины строк (решено Станиславом, 2026-12-12):** по умолчанию 255; исключения указаны у полей. В PostgreSQL ограничение длины работает только как проверка, на хранение не влияет. **[MVP]** — нужно в MVP, **[позже]** — заложено, но не строим. Все сущности, кроме Пользователя, несут `office` (Редакция) для row-level изоляции.

## 1. Люди и редакции

### Редакция (EditorialOffice) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| name | string(255) | |
| slug | string(64), unique | формат `^[a-z0-9-]+$` (решено Станиславом, 2026-12-12) |
| status | enum: active / suspended | обязательно, по умолчанию `ACTIVE` (решено Станиславом, 2026-12-12) |
| monthlyLimitRub | decimal | квота на общих ключах, ₽/мес |
| workMode | enum `SOLO` \| `TEAM`, nullable | `null` в БД — поведение `TEAM`; для кода — `getEffectiveWorkMode()` (трек 10) |
| demoArticle | → Материал, опц. | демо-материал офиса после онбординга (трек 10) |
| createdFromInvite | → Invite, опц. | из какого приглашения создана редакция (трек 10) |
Создание: в MVP редакции заводит администратор вручную, саморегистрации нет (это правило, а не атрибут).
Связи: 1–N Членство, 1–1 Настройки, 1–N Справочник, 1–N Профиль материала, 1–N Память, 1–N Материал, 1–N Подключение к модели, 1–N Запись расхода.

### Пользователь (User) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| username / email | string, unique | один аккаунт на человека; `username` — 64, `email` — 254 (максимум по RFC), решено Станиславом, 2026-12-12 |
| firstName | string(255) | стандартное поле Jmix (решено Станиславом, 2026-12-12; прежде `fullName`) |
| lastName | string(255) | стандартное поле Jmix (решено Станиславом, 2026-12-12) |
| password | string(255) | как в сгенерированном Jmix User; имя поля Jmix, хранит хеш пароля (в доках прежде `passwordHash`) |
| active | bool | |
| defaultOffice | → Редакция | редакция, открываемая по умолчанию после входа / в UI (решено Станиславом, 2026-12-12; прежде `currentOffice`). Текущая редакция на пользователе не хранится: она передаётся в каждом запросе путём `/offices/{id}/…`, доступ проверяется через `Membership` |
| kind | enum: human / agent | **решено Станиславом 2026-12-08, уточнено 2026-12-13:** признак типа исполнителя, человек или агент (в русском тексте — «человек / агент»). Агент — отдельный вид `User`, не роль в `Membership`; в редакции у агента обычное членство с ролью `editor` или `author`. В первый срез не входит, нужно до следующего среза. Обязательно, по умолчанию `human` (решено Станиславом, 2026-12-12). |
| onboardingState | enum `PENDING` \| `DONE` \| `SKIPPED`, nullable | трек 10; `null` — вне онбординга |
| preferredStartFlow | enum `CHECK_TEXT` \| `WRITER` \| `DEMO`, nullable | предпочитаемый сценарий после онбординга (трек 10) |
Связи: 1–N Членство, 1–N Уведомление. Глобальная (без `office`).

### Членство (Membership) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| user | → Пользователь | |
| office | → Редакция | |
| role | enum: editor / author (admin — позже) | |
| active | bool | |
| unique (user, office) | | |
Связи: от него — роли на материале, действия, брифы, решения по находкам. Оргмодель: пулы и навыки — [позже].

### Приглашение по ссылке (Invite) [трек 10, MVP админки]
Jmix `editlab_Invite`, таблица `EDITLAB_INVITE`. Одноразовые или многоразовые ссылки регистрации/онбординга (`https://<public-base-url>/invite/<token>`). Атрибуты: `token` (64, уникальный, генерируется при первом сохранении, в UI только для чтения), опциональная `label`, `maxUses` (int, ≥1, по умолчанию 1), `usedCount` (int, по умолчанию 0, только чтение в UI), опциональный `expiresAt`, опциональный `monthlyLimitRub`, опциональное `modelConnection` (только платформенное активное подключение), опциональный `defaultWorkMode` (`SOLO` \| `TEAM`), `active` (nullable boolean, по умолчанию true, не обязателен; `null` в БД трактуется как активно). Связи: 0–N `InviteRedemption`; 0–N `EditorialOffice.createdFromInvite`. Публичный API и активация — подзадача 10.2.

### Активация приглашения (InviteRedemption) [трек 10]
`editlab_InviteRedemption`, `EDITLAB_INVITE_REDEMPTION`: обязательные `invite`, `user`, `office`, `redeemedAt`. Запись создаётся при регистрации по ссылке (10.2); в 10.1 — только таблица и read-only отображение в админке.

### Приглашение в членство (Invitation) [позже]
email, office, role, token, expiresAt, status (sent / accepted / expired).

## 2. Настройки и справочники

### Настройки редакции (OfficeSettings) [MVP]
office (1–1), typographyRules (кавычки, тире, неразрывные пробелы; хранится как `@Lob` text с JSON внутри, не `jsonb` — отступление шага 1.2, решено 2026-12-12: у Jmix нет готового отображения JSON, `jsonb` через columnDefinition ненадёжен с EclipseLink; вернуться, когда появится отображение JSON), styleguide (→ Справочник), glossary (→ Справочник), enabledChecks (набор типов проверок; по умолчанию все; хранится как `@Lob` text, id `CheckType` через запятую — отступление шага 1.2, решено 2026-12-12: Jmix не поддерживает коллекции элементов-enum), defaultModelConnection (→ Подключение модели, опц.; может указывать на платформенное или редакционное подключение — проверяет резолвер шага 4.2), llmTraceEnabled (bool, по умолчанию false, меняет только admin; 2026-11-03). Уровни редактора и автора — [позже].

### Справочник (Dictionary) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| office | → Редакция | |
| kind | enum: styleguide / glossary / stopwords / … | |
| name | string(255) | |
| isDefault | bool | стартовый ИТ-набор |
Связи: 1–N Запись справочника.

### Запись справочника (DictionaryEntry) [MVP]
dictionary, term, variants (массив), preferred, rule / comment, severity. Длины (решено Станиславом, 2026-12-12): `term` и `preferred` — 255; `rule` и `comment` — свободный текст, `@Lob` (PostgreSQL `text`), без длины; `variants` хранится как `@Lob` text, по одному варианту в строке (простое TextArea в Studio/админке, без jsonb). У записи есть своя `office` (для row-level изоляции) помимо `dictionary`; сервис обязан держать её равной `dictionary.office` (решено 2026-12-12).

### Профиль материала (ArticleProfile) [MVP — минимально]
office, name (string(255); новость, аналитика, колонка, кейс), checkSet (1–N Пункт набора проверок; отложено до появления сущности `CheckSetItem`, в шаг 1.2 не входит — решено 2026-12-12). В MVP все проверки включены, профиль почти не влияет.

### Пункт набора проверок (CheckSetItem) [позже]
profile, checkType, mandatory, params (jsonb).

## 3. Входы

### Бриф (Brief) [позже]
office, author (→ Членство), title, idea (text), angle, whyNow, status (draft / submitted / accepted / returned / rejected), decidedBy, decisionComment. Связь: 0..1–N Материал (может ли бриф породить несколько — открыто).

### Заявка редакции (Order) [позже]
office, createdBy, title, brief text, deadline, assignee (→ Членство). 0..1–N Материал.

## 4. Материал и текст

### Материал (Article) — процессная сущность [MVP]
Прежде `Material`: английский идентификатор переименован 2026-12-12 (решено Станиславом), русское слово «материал» не меняется.

| Атрибут | Тип | Заметка |
|---|---|---|
| office | → Редакция | |
| number | Long | человекочитаемый номер, только чтение (решено Станиславом, 2026-12-12). Назначается при создании бином Jmix `Sequences`, своя последовательность на каждую редакцию (имя выводится, например, из id редакции), не `@JmixGeneratedValue`. Нумерация в пределах редакции, уникальность `(office_id, number)`: нет пропусков из-за других редакций, не раскрывает объёмы других редакций. После удаления не переиспользуется |
| title | string | |
| state | enum: assignment / draft / review / meaningClosed / readyToRelease / published / rejected (+ verified / agreed / corrected — позже) | |
| author | → Членство | автор материала (2026-11-03: вместо Роли на материале в MVP; для агента — человек, поставивший задание) |
| currentAssignee | → Членство | правит только он |
| profile | → Профиль материала | |
| requirementsText | text | требования — свободный текст |
| deadline | date | |
| source | enum: upload / paste / writer / brief / order | writer — пишет агент (2026-11-03) |
| brief / order | → Бриф / Заявка, опц. | |
| currentVersion | → Версия текста | последняя зафиксированная |
| workingDraft | jsonb | автосохраняемый черновик, без истории; в коде — `@Lob` text с JSON (решено 2026-12-13, как `OfficeSettings.typographyRules`) |
| workingDraftDirty | bool | есть незафиксированные правки |
| draftRevision | int | ревизия черновика для оптимистической блокировки `PUT /articles/{id}/draft` (`revision` в API); растёт только при сохранении черновика, не путать со штатным `version` (решено 2026-12-13) |
| processInstanceId | string | id экземпляра процесса во внешнем движке Flowable |
| outline | jsonb, опц. | план от писателя: тезисы, структура, угол; меняется через чат (2026-11-03) |
| publishedAt, publishedUrl | | ставится вручную |
| rejectReason, rejectedBy | | |
Связи: 1–N Версия, 1–N Документ-источник, 1–N Сообщение чата, 1–N Роль на материале [позже], 1–N Прогон, 1–N Находка, 1–N Обсуждение, 1–N Медиа, 1–N Действие, 1–N Импорт.

### Версия текста (TextVersion) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| article | → Материал | |
| number | int | 1, 2, 3… |
| document | jsonb | ProseMirror JSON по `../architecture/contracts/document-schema.md` (`schemaVersion`), блоки со стабильными ID |
| plainText | text | копия для поиска и проверок |
| hash | string | SHA-256 канонического JSON документа (hex; решено 2026-12-13) |
| reason | enum: manual / handover | ручная или при передаче |
| handoverFrom / To | → Членство, опц. | |
| comment | string | |
| committedBy | → Членство | |
| authorKind | enum: human / agent | кто автор версии; основа сравнения «агент / человек» (2026-10-16) |
| model | string, опц. | модель, если автор — агент |
| promptVersion | → Версия промпта, опц. | если автор — агент (2026-11-03) |
Неизменяема. Связи: 1–N Прогон, 1–N Якорь, 1–N Экспорт.

### Медиа (Media) [MVP]
article, blockId, kind (image), file (FileRef), caption, alt. Таблицы — блоки документа, отдельной сущности нет.

### Роль на материале (RoleAssignment) [позже]
article, membership, role (фактчекер, юрист, выпускающий, спикер…). 2026-11-03: в MVP ролей на материале нет (`../architecture/security-roles.md`, решение позже по журналу) — роль только в Членстве, автор — `Article.author`, исполнитель — `Article.currentAssignee`.

### Документ-источник (SourceDocument) [MVP] (2026-11-03)
Источник, по которому пишет агент и сверяет факты проверка. article, kind (url / file / note / transcript), url, file (FileRef), title, text (извлечённый), addedBy (→ Членство), addedAt. Не путать с enum `ArticleSource` (откуда пришёл текст материала). Ссылается из `Source.kind = article`.

### Сообщение чата (ChatMessage) [MVP] (2026-11-03)
article, authorKind (human / agent), membership (для человека), text, blockRefs (массив ID блоков), findingRefs (→ Находки), proposedChange (jsonb, опц.: предложенная правка, как автоправка), proposalStatus (open / accepted / rejected, опц.), promptVersion (→ Версия промпта, для агента), at. Только добавление.

## 5. Проверки и находки

### Прогон проверки (CheckRun) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| article, version | | всегда на зафиксированной версии |
| checkType | enum: typography / style / glossary / requirements / facts / risks / aiSignal | |
| scope | enum: full / changedBlocks | |
| blockIds | массив, опц. | для частичной перепроверки |
| initiator | → Членство | |
| selfCheck | bool | самопроверка автора |
| wave | int, опц. | номер волны процесса (1 / 2); `null` — ручной/API прогон |
| status | enum: queued / running / done / failed / outdated | |
| startedAt, finishedAt, error | | |
| report | jsonb | для требований — пункты, разобранные на лету |
| modelConnection | → Подключение | чей ключ |
| promptVersions | N–N → Версия промпта | какими версиями промптов шёл прогон (только утверждёнными), 2026-11-03 |
Паспорт = все прогоны материала. Связи: 1–N Находка, 1–N Запись расхода.

### Задание очереди (CheckJob) [MVP]
`CheckJob` — логическая единица очереди проверок, **не** Jmix-сущность. Хранение: строка в таблице **`scheduled_tasks`** (библиотека db-scheduler), воркеры в ядре.

| Смысл в модели | Поле `scheduled_tasks` |
|---|---|
| прогон / тип работы | `task_name` |
| ключ идемпотентности `(runId, blockId)` | `task_instance` |
| payload | `task_data` |
| блокировка | `picked`, `picked_by`, `last_heartbeat` |
| попытки | **`consecutive_failures`** (не отдельный `attempts`) |

Статус **не** enum в БД: выводится из состояния строки и политики db-scheduler (очередь / в работе / успех / сбой).

### Находка (Finding) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| article | → Материал | |
| run | → Прогон, опц. | пусто, если создал человек |
| type | enum: typography / style / glossary / requirement / fact / risk / aiSignal / gap / comment | |
| severity | enum: mandatory / advisory | держит переход или нет |
| title, explanation | text | |
| suggestion | text / jsonb | предложенная правка; автоправка |
| autoFix | bool | |
| status | enum: open / inProgress / accepted / rejected / withdrawn / outdated | |
| decidedBy, decidedAt, decisionComment | | |
| factVerdict | enum: confirmed / disputed / false / notFound, опц. | для фактов |
| claimStatus | enum ClaimStatus, опц. | для фактов: статус утверждения в фактчеке; ссылка — в Источнике (2026-10-16) |
| requirementQuote | text, опц. | цитата из требований |
| fingerprint | string | ключ для памяти «больше не показывать» |
| createdBy | → Членство / машина | |
Связи: 0..N Якорь (0 — находка на весь документ или «место не найдено», 2026-11-03, `../architecture/contracts/anchor.md`), 1–N Источник, N–N Запись справочника, 1–N Обсуждение, 0..1 Память.

### Якорь (Anchor) [MVP]
finding, version, blockId (только текстовый блок), startOffset, endOffset (полуинтервал, UTF-16), quote, prefix, suffix (до 32 символов, W3C Web Annotation), status (exact / relocated / lost). Новый якорь на каждую версию; фрагмент через несколько блоков — несколько якорей. Контракт — `../architecture/contracts/anchor.md`.

### Источник (Source) [MVP]
finding, url, title, snippet, retrievedAt, kind (web / dictionary / article / registry). article — документ-источник материала (SourceDocument, `../service/agent-writer.md`), registry — ответ ИноМаркера.

### Обсуждение (Discussion) [MVP]
article, finding (опц.), author (→ Членство), text, parent (ответ), resolved.

### Память редакции (EditorialMemory) [MVP — минимально]
office, fingerprint, checkType, scope (office / article), decision (doNotShow), createdBy (только редактор), sourceFinding. Отклонение автором в самопроверке — scope = article.

## 6. Процесс и работа

### Процессы BPMN (админка, Трек 7)

UI и валидация — [`../architecture/admin-ui.md`](../architecture/admin-ui.md) §«Трек 7». OpenAPI для админ-only сущностей не расширяем.

#### Определение процесса (ProcessDefinition) [Track 7]
Платформенное хранение исполняемого BPMN для админки (не row-level по редакции в MVP). Таблица `EDITLAB_PROCESS_DEFINITION`.

| Атрибут | Тип | Заметка |
|---|---|---|
| key | string, unique | `mvpArticleCycle` — совпадает с `ArticleCycleProcess.PROCESS_KEY` |
| name | string(255) | например «Цикл материала MVP» |
| deployedVersion | → ProcessVersion, опц. | указатель на версию, развёрнутую на все редакции |

В MVP одна строка на весь продукт; отдельное определение на редакцию — отложено (D1).

#### Версия процесса (ProcessVersion) [Track 7]
Таблица `EDITLAB_PROCESS_VERSION`; уникальность `(definition_id, version_no)`.

| Атрибут | Тип | Заметка |
|---|---|---|
| definition | → ProcessDefinition | |
| versionNo | int | 1, 2, 3… |
| bpmnXml | text (`@Lob`) | полный XML definitions; после сохранения не меняется |
| sha256 | string(64) | hex SHA-256 от `bpmnXml` (аналогично идее `TextVersion.hash` и имени деплоя) |
| status | ProcessVersionStatus | см. §9 |
| comment | text, опц. | заметка админа |
| validatedAt | datetime, опц. | успешная серверная проверка без ошибок |
| validationResult | text (`@Lob`), опц. | JSON: `{ "errors": [], "warnings": [] }` |
| deployedAt / deployedBy | datetime / → Пользователь | последний успешный платформенный деплой этой версии |

Имя деплоя во внешнем движке **не храним** в сущности: оно детерминировано — `article-cycle-` + первые 12 hex от `sha256` (как `ProcessDeployer` сегодня). Деплой в админке идёт по всем `EditorialOffice` через существующий `EngineClient`.

**Правила:**

- Новый XML → новая строка `ProcessVersion`; правка = новая версия, не update `bpmnXml`.
- **Сид (7.4):** при пустой БД импорт classpath `processes/article-cycle.bpmn` как `versionNo = 1`, `status = deployed` (это уже то, что крутит движок), `sha256` согласован с деплоером; идемпотентно.
- Деплой разрешён только для версии в статусе `validated` или `deployed`; после деплоя — `deployed`, обновляется `ProcessDefinition.deployedVersion`.
- Отдельного шага «утверждение» нет: прошла валидацию без ошибок → можно деплоить (D1).

### Действие в списке (WorkAction) [MVP → 9.2 полиморфный]
**9.2:** `subjectType` (`ARTICLE` \| `DIGEST` \| `GLOSSARY_ENTRY`), `subjectId`, `subjectTitle` (денормализованный заголовок), `office`, `membership`, `actionType`, `taskId`, `status`, `createdAt`. Колонка `ARTICLE_ID` и обязательная связь с материалом убраны; backfill из статей при миграции. REST `WorkAction` без вложенного `article`; срок (`deadline`) в API только для `ARTICLE`. «Мои действия» = открытые действия членства + задачи в пуле редактора (`review`, `close_meaning`, `release`, `proofread`, `digest_select`, `glossary_review`). **Решено 2026-12-08:** у агента своё членство (роль `editor` или `author`; значение `agent` у `MembershipRole` убрано, решено 2026-12-13), поэтому `WorkAction.membership` работает без изменений и для его user task (`tWriter`, тип `write`).

### Решение о выпуске (ReleaseDecision) [MVP — минимально]
article, decidedBy, decidedAt, version, comment. **Реализовано в 5.7** (таблица `EDITLAB_RELEASE_DECISION`, запись при действии `ready`).

### Согласование (Approval) [позже]
article, version, approver, kind (author / speaker / lawyer), status, comment. Внешний доступ (ExternalAccess) [позже]: approval, token, expiresAt.

### Исправление после выхода (PostReleaseFix) [позже]
article, feedbackSource, summary, version.

### Уведомление (Notification) [позже, в MVP — минимально]
user, article, kind, text, read.

### Событие (Event) [MVP]
Пользовательский лог (не Entity Log Jmix). office, article (опц.), actor (→ Членство или машина), at, type, summary (короткий текст), targetType + targetId (версия, прогон, находка, экспорт), payload (jsonb). Пишут сервисы ядра и обработчик вебхуков движка, выполняющие действие. Только добавление, не меняется.
Типы: article.created, article.changed, action.created, chat.message, chat.delta, version.committed, article.handed_over, run.started, run.finished, run.failed, finding.decided, state.changed, exported, published, rejected, dictionary.changed, settings.changed, byok.key.failed.
`article.changed`, `action.created`, `chat.delta` (фрагмент потокового ответа агента, в лог не пишется) — сигналы обновления для SSE (`../architecture/api.md`); в ленту можно не выводить.
Видимость: как у материала; события редакции без материала (справочники, настройки) — всем членам редакции.

## 7. Импорт и экспорт

### Импорт (Import) [MVP]
article, sourceKind (docx / paste), file, converter (pandoc / docx4j), status, warnings (jsonb), resultVersion.

### Экспорт (Export) [MVP]
version, format (docx / md), file, createdBy. В коде (шаг 1.3): `version` → `textVersion`, `createdBy` → `createdByMembership`, чтобы не путать со штатными полями `version` (оптимистическая блокировка) и `createdBy` (аудит); у `Media`, `Import`, `Export` своя `office` для row-level изоляции. `Import.article` необязателен: импорт создаётся до материала.

## 8. Модели и деньги

### Подключение к модели (ModelConnection) [MVP] (2026-12-20)
Хостовая сущность Editorial Lab; секреты и универсальные поля провайдера — в аддоне `digitilius-llm-connection` (`LlmConnection`, таблица `LLM_MODEL_CONNECTION`: provider, purpose/kind, baseUrl, зашифрованный API-ключ, модели чата/эмбеддинга и пр.). Связь 1–1, обязательная: `llmConnection` → `LlmConnection` (уникальный `LLM_CONNECTION_ID`; каскадного удаления строки аддона нет). `office` (опц.; пусто = платформенное подключение), `supportsWebSearch` (bool), `active` (bool). BYOK редакции правит роль `editor` (2026-11-03, `../architecture/security-roles.md`); row-level изоляция по `office` (платформенные строки с `office == null` участникам редакции не видны). Резолвер (шаг 4.2): подключение редакции, иначе общее; `OfficeSettings.defaultModelConnection` может ссылаться на платформенное или редакционное подключение.

### Запись расхода (UsageRecord) [MVP]
| Атрибут | Тип | Заметка |
|---|---|---|
| office | → Редакция | на кого относится |
| run | → Прогон | |
| article, blockId, membership | | для аналитики |
| connection | → Подключение | |
| ownKey | bool | на ключах редакции — не в квоту |
| kind | enum: tokens / search | |
| inputTokens, outputTokens, searchCalls | int | |
| costRub | decimal | |
| at | datetime | |
| purpose | enum Purpose: check / writing / chat | цель вызова (2026-11-03, `../architecture/contracts/llm-gateway.md`) |
| promptVersion | → Версия промпта | |
| attempt | int | номер попытки; каждая попытка, включая неудачные и ремонтные, — отдельная запись |
| estimated | bool | токены оценены токенизатором (оборванный поток без usage) |
costRub — пусто до решения по деньгам.

### Отладочный журнал LLM (LlmTrace) [MVP] (2026-11-03)
office, usageRecord (→ Запись расхода), correlationId, promptVersion, model, request (text, с подстановками), response (text), at. Пишется только если админ включил трассировку для редакции (`OfficeSettings.llmTraceEnabled`, по умолчанию выкл.); хранится 14 дней, удаляет задача db-scheduler. Видит только `admin`.

### Аудит и квоты (AuditQuota) [MVP]
office, period (месяц), limitRub, spentRub (по общим ключам), blockedAt. Плюс штатный аудит Jmix.

### Промпт (Prompt) [MVP] (2026-11-03)
Ведёт админ платформы (`../architecture/admin-ui.md`). code (уникальный в пределах office: `writer.outline`, `writer.draft`, `writer.rewrite`, `writer.fix_findings`, `writer.destamp`, `chat`, `check.style_stamps`, `check.requirements`, `check.facts`…), purpose (check / writer / chat), office (пусто = общий; заполнено — для конкретной редакции), checkType (опц.), description. Связи: 1–N Версия промпта.

### Версия промпта (PromptVersion) [MVP] (2026-11-03)
| Атрибут | Тип | Заметка |
|---|---|---|
| prompt | → Промпт | |
| number | int | 1, 2, 3… |
| text | text | шаблон промпта |
| model | string, опц. | рекомендуемая модель |
| params | jsonb | температура и прочее |
| status | PromptStatus | draft → on_review → approved → retired |
| author | → Пользователь | |
| reviewer | → Пользователь | человек, проверивший версию |
| reviewComment | text | |
| reviewedAt, approvedAt, retiredAt | datetime | |
Правила: текст неизменяем после `on_review` (правка = новая версия). Проверки и писатель берут **только** версию `approved`; у промпта не больше одной `approved` — утверждение новой переводит прежнюю в `retired`. Нет утверждённой версии — блок не запускается, причина видна в прогоне. Использованная версия пишется в `CheckRun.promptVersions`, `ChatMessage.promptVersion`, `TextVersion.promptVersion`. Ревью — всегда человеком; ревьюер ≠ автор — желательно, но пока админ один (открыто).

## Открытые вопросы
- Способ и оплата веб-поиска — открыто, отложено (2026-11-03).
- Деньги (цены, стоимость, квоты, `UsageKind` vs цели расхода писателя) — позже (2026-11-03).
- Один бриф — несколько материалов.
- Роль админа платформы (админа редакции в MVP нет; BYOK — `editor`).
- Смешение своих и общих ключей (деньги позже). Отказ ключа редакции — решено 2026-11-03: ошибка и уведомление, без перехода на общий ключ.

## 9. Перечисления (Jmix EnumClass)

По [документации Jmix](https://docs.jmix.io/jmix/data-model/enumerations.html): enum реализует `EnumClass<Integer|String>`, в БД хранится `id`, а не `ordinal()`/`name()`; константы можно переименовывать и переставлять, пока id неизменны; неизвестный id грузится как null.

Правило: **Integer** — где важна последовательность (статусы, этапы, важность), id с шагом 10, чтобы вставлять промежуточные значения без перенумерации; сортировка по колонке = порядок в процессе. **String** — для прочих, id короткий и читаемый (`docx`, `editor`).

### Integer (порядок важен)
| Enum | Значения (id) | MVP |
|---|---|---|
| ArticleState | ASSIGNMENT 10, DRAFT 20, REVIEW 30, MEANING_CLOSED 40, VERIFIED 50, AGREED 60, READY_TO_RELEASE 70, PUBLISHED 80, CORRECTED 90, REJECTED 100 | все, кроме VERIFIED, AGREED, CORRECTED; эти три в MVP в API не отдаются (в `openapi.yaml` их нет), попадание в API — явная ошибка, не отображение (решено 2026-12-13) |
| CheckRunStatus | QUEUED 10, RUNNING 20, DONE 30, FAILED 40, OUTDATED 50 | да |
| FindingStatus | OPEN 10, IN_PROGRESS 20, ACCEPTED 30, REJECTED 40, WITHDRAWN 50, OUTDATED 60 | да |
| FindingSeverity | MANDATORY 10, ADVISORY 20 | да |
| FactVerdict | FALSE 10, DISPUTED 20, NOT_FOUND 30, CONFIRMED 40 | да (сначала худшее) |
| ClaimStatus | LIKELY_FALSE 10, UNVERIFIED 20, CONFIRMED_WEB 30, CONFIRMED_SOURCE 40 | да (сначала худшее) |
| AnchorStatus | EXACT 10, RELOCATED 20, LOST 30 | да |
| WorkActionStatus | OPEN 10, DONE 20 | да |
| ImportStatus | PENDING 10, DONE 20, FAILED 30 | да |
| EditorialOfficeStatus | ACTIVE 10, SUSPENDED 20 (прежде в доках `OfficeStatus`; 2026-12-12 решено оставить Integer, как в коде) | да |
| BriefStatus | DRAFT 10, SUBMITTED 20, RETURNED 30, ACCEPTED 40, REJECTED 50 | позже |
| InvitationStatus | SENT 10, ACCEPTED 20, EXPIRED 30 | позже |
| ApprovalStatus | REQUESTED 10, OBJECTED 20, APPROVED 30, DECLINED 40 | позже |
| PromptStatus | DRAFT 10, ON_REVIEW 20, APPROVED 30, RETIRED 40 | да |

### String (порядок не важен)
| Enum | Значения (id) | MVP |
|---|---|---|
| ProcessVersionStatus | DRAFT "draft", VALIDATED "validated", DEPLOYED "deployed", RETIRED "retired" | трек 7: `validated` — проверка без ошибок; отдельного approved нет |
| UserKind | HUMAN "human", AGENT "agent" (читаемые id, как в коде; решено Станиславом, 2026-12-12) | признак `User.kind` |
| MembershipRole | EDITOR "editor", AUTHOR "author" (читаемые id, как в коде; решено Станиславом, 2026-12-12–13); admin — позже | да: editor, author |
| ArticleRole | factchecker, lawyer, releaser, speaker | позже (2026-11-03) |
| DictionaryKind | styleguide, glossary, stopwords | да |
| ArticleSource | upload, paste, writer, brief, order | upload, paste, writer (2026-11-03) |
| VersionReason | manual, handover | да |
| AuthorKind | human, agent | да |
| CheckType | typography, style, glossary, requirements, facts, risks, ai_signal | да |
| RunScope | full, changed_blocks | да |
| FindingType | typography, style, glossary, requirement, fact, risk, ai_signal, gap, comment | да |
| SourceKind | web, dictionary, article, registry | да |
| MemoryScope | office, article | да |
| WorkActionType | self_check, write, review, close_meaning, release | да |
| ImportFormat | docx, paste | да |
| Converter | pandoc, docx4j | да |
| ExportFormat | docx, md | да |
| MediaKind | image | да |
| ConnectionKind | chat, embedding | да |
| SourceDocumentKind | url, file, note, transcript | да |
| PromptPurpose | check, writer, chat | да |
| ProposalStatus | open, accepted, rejected | да |
| UsageKind | tokens, search | да |
| Purpose | check, writing, chat | да (2026-11-03) |
| EventType | см. «Событие» | да |
| WorkMode | SOLO, TEAM | да (трек 10) |
| OnboardingState | PENDING, DONE, SKIPPED | да (трек 10) |
| StartFlow | CHECK_TEXT, WRITER, DEMO | да (трек 10) |
| ApprovalKind | author, speaker, lawyer | позже |
| NotificationKind | action_assigned, check_done, mention | позже |

CheckType и FindingType раздельно: в находках есть gap и comment от человека, а одна проверка (risks) со временем может давать находки нескольких типов.

## Трек 9 (план модели, шаг 9.0)

План Liquibase/Jmix — в подзадаче 9.1; здесь только перечень. Не путать **OfficeProcess** (настройка процессов офиса) и **ProcessDefinition** (админка BPMN, трек 7).

- **OfficeFeedSource** (Jmix `editlab_OfficeFeedSource`, `EDITLAB_OFFICE_FEED_SOURCE`) — URL-источники дайджеста офиса: `office`, опциональный `title`, обязательный `url` (до 2048), обязательный `kind` (`OfficeFeedSourceKind`: `RSS` \| `ATOM` \| `HTML`, по умолчанию RSS), флаг `active` (nullable boolean, дефолт true, не обязателен). Уникальность `(office, url)`; при удалении редакции — CASCADE. В OpenAPI Track 9 поле `kind` появится в 9.6.
- **Digest** (`editlab_Digest`, `EDITLAB_DIGEST`) — экземпляр цикла дайджеста: `office`, обязательные `processKey` (обычно `digestCycle`) и `status` (`DigestStatus`: `COLLECTING` \| `SELECTION` \| `COMPLETED`, дефолт `COLLECTING`), опциональные `periodStart` / `periodEnd` (если пусты, коллектор 9.4 выставляет `periodEnd = now`, `periodStart` = `periodEnd` последнего `COMPLETED` дайджеста той же редакции и `processKey` с `periodEnd ≤` эффективного конца, иначе `periodEnd − 7` суток), опциональный `processInstanceId` (id экземпляра Flowable, varchar 255), опциональный `scheduledSlot` (момент слота cron для запланированного старта; `null` для ручного). Уникальный индекс `(office, processKey, scheduledSlot)` — один дайджест на слот. Аудит через `createdDate`. Поле `status` в API — в 9.6.
- **DigestItem** (`editlab_DigestItem`, `EDITLAB_DIGEST_ITEM`) — пункт дайджеста: `digest`, опциональный `feedSource` (FK `onDelete SET NULL`, `sourceUrl` хранится денормализованно), обязательный `title`, опциональные `publishedAt`, `summary`, `recommendation`, флаг `selected` (nullable, дефолт false), опциональный `translationMode` (`full` \| `summary`), `assistantNote`, опциональный `createdArticle` (материал перевода после `complete-selection`, FK `onDelete SET NULL`). При удалении дайджеста — CASCADE по `digest_id`.
- **WorkAction** — полиморфный субъект (`subjectType`, `subjectId`, `subjectTitle`; без обязательного `article`).
- **WorkActionType** — + `digest_select`, `proofread`, `glossary_review` (и `release` где применимо).
- **Article** — + `translationMode`, связь `digestItem` (FK `onDelete SET NULL`, уникальный индекс), `sourceLanguage`; для материала из дайджеста `source` может быть `null`; оригинал → `SourceDocument` kind=url.
- **OfficeProcess** (Jmix `editlab_OfficeProcess`, таблица `EDITLAB_OFFICE_PROCESS`) — привязка редакции к ключу Flowable: `office`, `processKey`, `subjectType` (`ARTICLE` \| `DIGEST` \| `GLOSSARY_ENTRY`), `triggerType` (`MANUAL` \| `SCHEDULED`), опционально `cron` и `timeZone`, флаги `isDefault` и `active` (boolean с дефолтами, не обязательны), опциональный `lastTriggeredAt` (якорь планировщика: `null` до первого тика, иначе слоты ≤ этого момента считаются обработанными). Уникальность `(office, processKey)`; один default на пару `(office, subjectType)`. Существующие редакции получают default `mvpArticleCycle` для `ARTICLE`; новые — автоматически при создании офиса.
- **GlossaryDecision** (`editlab_GlossaryDecision`, `EDITLAB_GLOSSARY_DECISION`) — журнал решений редактора по термину: `office`, `entry` (FK, CASCADE), опциональный `article`, `decision` (`approve` \| `reject`), `rationale`, `decidedBy` (FK Membership, nullable), `decidedAt`, опциональный `sourceTaskId` (BPMN task id). REST: `GET|POST /offices/{id}/glossary-decisions`; поля API `decidedAt`, `decidedBy`, `sourceTaskId`.
- **DictionaryEntry.status** — в REST (`APPROVED` \| `PENDING_REVIEW` \| `ARCHIVED`); create/patch; при активном `glossaryTermApproval` прямое изменение терминального статуса из `PENDING_REVIEW` блокируется (409).
- **Finding.glossaryEntryId** — опционально для находок спорного термина (`PENDING_REVIEW` в тексте); тип находки `glossary`, severity `advisory`.
- **ArticlePublication** (`editlab_ArticlePublication`, `EDITLAB_ARTICLE_PUBLICATION`) — метаданные публикации материала: `office`, уникальный `article` (FK CASCADE), опциональный `targetId` (UUID, FK на `PublicationTarget` с `onDelete SET NULL`), `categoriesJson` / `tagsJson` (массивы строк в CLOB), `attribution`, `originalPublishedAt`, `editorNote`, `aiDisclosure` (nullable boolean, дефолт false), `externalUrl`, `externalId` (id поста на стороне адаптера, только БД, не в REST). REST: `GET|PUT /articles/{id}/publication` (GET без lazy-create — дефолт из дайджеста только в ответе); `GET /articles/{id}/release-gate` — чек-лист стандартов (7 строк, порог устаревания оригинала 36 мес. только в summary) и предпросмотр committed version. Пометка свежести не хранится в БД. REST офиса: `GET|POST /offices/{id}/publication-targets` (секреты только write-only при создании).
- **PublicationTarget** — цель публикации офиса (9.14): `adapterType` (строка, известные значения — по зарегистрированным `PublicationAdapter`), `targetKey` (уникален в офисе; переменная процесса `targetKey`), `endpoint` (базовый URL без userinfo), `credentialsEncrypted` (один зашифрованный JSON с ключами адаптера; в REST/UI секреты не отдаются), `active` (boolean, по умолчанию true, не обязателен).
- **PromptPurpose** — значение `translation`.

Норматив: [`architecture/track-9-contracts.md`](../architecture/track-9-contracts.md).

### Статусы утверждений в фактчеке (2026-10-16)
Каждое утверждение из инвентаря фактов получает ClaimStatus: **подтверждено по источнику** (источник материала), **подтверждено в вебе**, **не удалось подтвердить**, **скорее неверно** — со ссылкой (Источник: article / web). Находками становятся только «не удалось подтвердить» и «скорее неверно»; подтверждённые видны в сводке прогона (`CheckRun.report`). FactVerdict остаётся решением фактчекера по находке.

### Профиль площадки (2026-10-17, решено в принципе)
Бывшие «Образцы площадки». Профиль целевой площадки (Хабр, CNews, Шторм…) у редакции: образцы публикаций (url или текст, извлечённый текст), пороги (длина фраз и вложенность, разговорность, «вы» / «мы», грамматические сигналы, сигнал ИИ), глоссарий терминов. Пользуются проверка и писатель (`../service/style-guide.md`, «Профиль площадки»). Материал ссылается на целевую площадку; нет образцов — система просит их при проверке. Атрибуты не детализированы.
