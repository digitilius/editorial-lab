# Трек 9: контракты bpms.ru в ядре (шаг 9.0)

> **2026-12-25.** Нормативный дизайн трека 9: целевой OpenAPI, BPMN-контракты, модель данных. Продуктовый контекст — спецификация «Проект модернизации BPMS.RU» v0.3 от 02.12.2026 (еженедельный дайджест → отбор → перевод с глоссарием и проверками → вычитка → шлюз выпуска → публикация).

## Цель и границы трека 9

- **bpms.ru** — обычная редакция (офис) в той же кодовой базе, со **своими** процессами и настройками; **отдельного Gradle-аддона** bpms.ru нет (решение 2026-12-25).
- **Без шимов** обратной совместимости для `WorkAction`: целевая модель с `subjectType` / `subjectId` / `subjectTitle` заменяет обязательное поле `article`; слияние в [`api/openapi.yaml`](../../api/openapi.yaml) — шаг **9.2**, не 9.0.
- Шаг **9.0** — только дизайн и артефакты: этот документ, [`api/track-9/openapi-track-9.yaml`](../../api/track-9/openapi-track-9.yaml), три BPMN в [`docs/process/`](../process/). Без Java, Liquibase, правок `article-cycle.bpmn` и сидов в `backend/src/main/resources/processes/`.

## Решения D1–D6 (2026-12-25)

| ID | Решение | Следствие |
|----|---------|-----------|
| **D1** | Шаги ИИ — external worker topics, исполнитель — агент офиса (`User.kind=agent`) через LLM gateway | Topics: `digest.collect`, `translation.draft`, `checks.enqueue`, `checks.expire`, `translation.revise`, `publish.article`, `glossary.apply`. Нет `delegateExpression` в BPMN. |
| **D2** | Несколько процессов на офис через **OfficeProcess** | Поля: office, processKey, subjectType, trigger (`MANUAL` \| `SCHEDULED`), cron, timeZone, isDefault, active (boolean **не обязательны** в API). Один default на subjectType. Существующие офисы: default `mvpArticleCycle` для `ARTICLE`. **db-scheduler** стартует SCHEDULED; guard от дубля запуска. После отбора кандидатов **ядро** создаёт Articles и стартует `translationCycle` с `businessKey=articleId` — **без** call activity / multi-instance в BPMN. |
| **D3** | Полиморфный **WorkAction** | `subjectType`: `ARTICLE` \| `DIGEST` \| `GLOSSARY_ENTRY`; `subjectId`, `subjectTitle`; поле `article` **убирается**, дублирующих legacy-полей нет. |
| **D4** | Перевод и глоссарий в промпте | `PromptPurpose.TRANSLATION`; контекст: утверждённые + pending terms. Оригинал — `SourceDocument` `kind=url`. `Article.translationMode` (full/summary), `digestItem`, `sourceLanguage`. |
| **D5** | Термины и журнал | `DictionaryEntry.status` в REST; журнал **GlossaryDecision**; находки спорных терминов — группа **PENDING_REVIEW**; опциональный BPMN `glossaryTermApproval`. |
| **D6** | Публикация channel-agnostic | Topic **`publish.article`** (опц. переменная `targetKey` для нескольких целей в офисе). Ядро: SPI **PublicationAdapter** + external worker `PublishExternalWorker`. **PublicationTarget**: `adapterType` (напр. `wordpress`), `targetKey`, endpoint, credentials (секреты не в ответах API). WordPress (REST + Application Password) — **плагин адаптера** (пакет / submodule в **9.14**), ядро и BPMN **не** знают WordPress. Будущие каналы: Telegram, VK, webhooks, другие CMS. **Нигде** не использовать CMS-специфичные topics публикации (только `publish.article`). |
| | **Boolean в API/БД** | Boolean-поля **никогда** не mandatory: не в `required` OpenAPI, не `@NotNull` / `@Column(nullable=false)` с Jmix mandatory — всегда defaults. |

## Исполнение шагов ИИ (D1)

`ExternalJobRunner` обрабатывает topics из таблицы выше, действуя от имени агента редакции (членство + LLM gateway), по тому же паттерну, что `checks.enqueue` в MVP.

## Процессы редакции (D2)

Сущность **OfficeProcess** связывает офис с ключом Flowable (`digestCycle`, `translationCycle`, `glossaryTermApproval`, …), типом субъекта и расписанием. Тик db-scheduler → выбор default scheduled process → старт с `tenantId=officeId` и business key (`digestId`, `articleId`, `entryId`).

## Модель данных (план 9.0)

| Сущность | Назначение |
|----------|------------|
| OfficeFeedSource | URL источников дайджеста |
| Digest, DigestItem | Период, пункты, selected, translationMode, assistantNote |
| WorkAction | Полиморфный субъект (см. D3) |
| WorkActionType | + `digest_select`, `proofread`, `release` (reuse где подходит), `glossary_review` |
| Article | + translationMode, digestItem, sourceLanguage; оригинал через SourceDocument url |
| GlossaryDecision | Журнал решений редактора |
| PublicationTarget, ArticlePublication | Публикация и метаданные (без секретов в REST) |
| OfficeProcess | Конфигурация процессов офиса |

**Проверки:** одна волна для переводов в `translationCycle`; требования в волне 1; `facts` отключён через `enabledChecks` офиса/процесса.

## Целевой OpenAPI

Файл: [`api/track-9/openapi-track-9.yaml`](../../api/track-9/openapi-track-9.yaml).

**Почему [`api/openapi.yaml`](../../api/openapi.yaml) не меняется в 9.0:** backend `openApiGenerate`, frontend `openapi-typescript` и CI **oasdiff** (springdoc vs контракт) жёстко привязаны к основному файлу; ломающая смена `WorkAction` до реализации мапперов (9.2) роняет сборку и даёт ложные breaking.

**Слияние:** 9.2 — `WorkAction` и связанные пути; остальные операции — в соответствующих подзадачах.

### Стиль действий

Зеркалируем материалы: отдельные корни ресурсов — `POST /digests/{id}/actions/{action}`, `POST /glossary-entries/{id}/actions/{action}`; `GET /actions` — опциональный query `subjectType`.

### Таблица целевых операций

| Метод | Путь | Назначение |
|-------|------|------------|
| GET | `/actions` | Список действий; filter `subjectType` |
| GET/POST | `/offices/{officeId}/feed-sources` | Источники дайджеста |
| PATCH/DELETE | `/offices/{officeId}/feed-sources/{sourceId}` | |
| GET | `/offices/{officeId}/digests` | Список дайджестов |
| GET | `/offices/{officeId}/digests/{digestId}` | Дайджест с items |
| PATCH | `/offices/{officeId}/digests/{digestId}/items` | selected, translationMode, assistantNote |
| POST | `/digests/{digestId}/actions/{action}` | Завершение отбора (user task) |
| GET/POST | `/offices/{officeId}/office-processes` | OfficeProcess |
| PATCH | `/offices/{officeId}/office-processes/{id}` | cron, active, isDefault |
| GET/PUT | `/articles/{id}/publication` | ArticlePublication |
| GET/POST | `/offices/{officeId}/publication-targets` | Цели (adapterType, без секретов) |
| GET/POST | `/offices/{officeId}/glossary-decisions` | Журнал |
| PATCH | `/offices/{officeId}/dictionaries/{d}/entries/{e}` | status в DictionaryEntry |
| POST | `/glossary-entries/{id}/actions/{action}` | Согласование термина (BPMN path) |

## BPMN (контрактные диаграммы, не сиды)

Файлы в [`docs/process/`](../process/) — **не** деплоятся автоматически в 9.0; норматив для валидаторов и реализации 9.x.

### digestCycle

| | |
|--|--|
| **Ключ** | `digestCycle` |
| **businessKey** | `digestId` |
| **subjectType** | `DIGEST` |
| **Старт** | none; ядро / db-scheduler |
| **Элементы** | `start` → `stCollect` (`digest.collect`) → `tSelect` → `gwCandidates` → `endNoCandidates` \| `endDone` |
| **Переменные** | digestId, officeId, hasCandidates ('true'/'false'), agentId (опц.) |
| **Topics** | digest.collect |
| **Messages** | — |

После `tSelect` ядро создаёт Articles и стартует `translationCycle` (документация на ветке «есть кандидаты»).

### translationCycle

| | |
|--|--|
| **Ключ** | `translationCycle` |
| **businessKey** | `articleId` |
| **subjectType** | `ARTICLE` |
| **Граф** | `stDraft` → `stWave1` → `evGw` (`runsFinished` \| `${waveTimeout}` → `stExpire1`) → `tProofread` → `gwProofread` → `stRevise` \| `tRelease` → `gwRelease` → `stPublish` → `stGlossary` → `endPublished` |
| **Topics** | translation.draft, checks.enqueue, checks.expire, translation.revise, publish.article, glossary.apply |
| **Messages** | runsFinished |
| **Переменные** | articleId, officeId, waveTimeout; targetKey (опц.); proofreadDecision, releaseDecision |

Волны 2 MVP нет. Паттерн ожидания волны 1 — как [`article-cycle.bpmn`](../process/article-cycle.bpmn).

### glossaryTermApproval

| | |
|--|--|
| **Ключ** | `glossaryTermApproval` |
| **businessKey** | `entryId` |
| **subjectType** | `GLOSSARY_ENTRY` |
| **Граф** | `tApproveTerm` → `gwTermDecision` → `endRejected` \| `stApply` (`glossary.apply`) → `endApproved` |
| **Topics** | glossary.apply |
| **Прямое утверждение** | Без BPMN в ядре (REST), если процесс офиса не привязан |

## Отличия от mvpArticleCycle

| MVP | bpms.ru |
|-----|---------|
| Один авторский цикл | Дайджест + N независимых переводов |
| gwWriter, tDraft, tReview, волна 2 | translation.draft, proofread, release gate, publish.article |
| Ручной «publish» на tRelease | Публикация — external publish.article |

## Подзадачи 9.1–9.15 (кратко)

| Шаг | Содержание |
|-----|------------|
| 9.1 | `OfficeProcess` (subjectType, MANUAL/SCHEDULED, cron/TZ, isDefault, active), валидатор по ключу процесса, целевой деплой из админки |
| 9.2 | Полиморфная проекция задач и `WorkAction` (`subjectType`, `subjectId`, `subjectTitle`); слияние `WorkAction` в `api/openapi.yaml` |
| 9.3 | `OfficeFeedSource`, `Digest`, `DigestItem`, миграции, админка источников |
| 9.4 | Сборщик дайджеста RSS/Atom/HTML через `SafeUrlFetcher`, LLM-сводки, `digest.collect` |
| 9.5 | Запуск процессов по расписанию (`db-scheduler`, cron/TZ редакции, защита от дублей) |
| 9.6 | API дайджеста и отбора кандидатов, запуск `translationCycle` (`businessKey=articleId`), ветка «нет кандидатов» |
| 9.7 | Экран еженедельного дайджеста (П.2), «Мои действия» с полиморфным `subjectType` |
| 9.8 | Режим перевода Писателя (`PromptPurpose.TRANSLATION`, глоссарий, full/summary), `translation.draft` / `translation.revise` |
| 9.9 | Исполнение `translationCycle`, волны проверок на процесс/редакцию |
| 9.10 | Трёхколоночная вычитка: оригинал, перевод, находки (П.3) |
| 9.11 | Решения по терминам: `status` в REST, `GlossaryDecision`, находки `PENDING_REVIEW`, прямое утверждение и `glossaryTermApproval` |
| 9.12 | Карточка решения по термину, журнал, задача согласования (П.5) |
| 9.13 | `ArticlePublication`, чек-лист стандартов, предпросмотр на шлюзе выпуска (П.6) |
| 9.14 | `PublicationAdapter` SPI, `PublishExternalWorker` (`publish.article`), изолированный адаптер WordPress (`adapterType=wordpress`) |
| 9.15 | Сквозной приёмочный прогон и настройка редакции bpms.ru |

## Верификация 9.0

- XML + bpmn-moddle: refs и BPMNDI; topics ∈ D1.
- `npx @redocly/cli@2.91.0 lint api/track-9/openapi-track-9.yaml`
- В новых файлах нет CMS-специфичных topics публикации (только `publish.article`).