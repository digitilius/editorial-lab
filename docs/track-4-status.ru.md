# Трек 4: LLM-шлюз — статус и приёмка

[English version](track-4-status.md)

Родительская задача [#249](https://github.com/digitilius/editorial-lab/issues/249) — LLM-шлюз Editorial Lab
поверх Jmix-аддона [`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection).
Контракт — [`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md). Подзадача
**4.8** ([#258](https://github.com/digitilius/editorial-lab/issues/258)) добавляет эту страницу (`Closes #258`);
родитель закрывается отдельно. Часть 2 ниже — три LLM-блока проверок (родитель
[#293](https://github.com/digitilius/editorial-lab/issues/293)); детали шлюза — в части 1.

## Часть 1: LLM-шлюз (родитель [#249](https://github.com/digitilius/editorial-lab/issues/249))

## Статус (2026-12-20)

Аддон `online.digitilius:llm-connection-*` публичный, в GitHub Packages (`0.2.0`, `0.2.1`); публичный CI и форки
получают его со стандартным `GITHUB_TOKEN`.

| Шаг | Задача | Название |
| --- | --- | --- |
| 4.0 | [#250](https://github.com/digitilius/editorial-lab/issues/250) | Зависимость от аддона, пароль шифрования |
| 4.1 | [#251](https://github.com/digitilius/editorial-lab/issues/251) | Сущности: `ModelConnection`, `UsageRecord`, `Prompt`, `PromptVersion`, `LlmTrace` |
| 4.2 | [#252](https://github.com/digitilius/editorial-lab/issues/252) | SPI шлюза, резолвер подключения, реестр промптов |
| 4.3 | [#253](https://github.com/digitilius/editorial-lab/issues/253) | `LlmGateway.call()`: повторы, структурированный ответ, `UsageRecord` |
| 4.4 | [#254](https://github.com/digitilius/editorial-lab/issues/254) | `LlmGateway.stream()` с учётом расхода |
| 4.5 | [#255](https://github.com/digitilius/editorial-lab/issues/255) | Ревью версий промптов и экраны админа |
| 4.6 | [#256](https://github.com/digitilius/editorial-lab/issues/256) | Отладочный журнал `LlmTrace` |
| 4.7 | [#257](https://github.com/digitilius/editorial-lab/issues/257) | BYOK: событие `byok.key.failed`, REST, экран админа |
| 4.8 | [#258](https://github.com/digitilius/editorial-lab/issues/258) | Документация |

## Что делает шлюз

- **Порядок подключений:** активное подключение редакции (BYOK), затем `OfficeSettings.defaultModelConnection`, затем
  платформенное. Отказ ключа BYOK (401/403) не переключает молча на платформенный ключ: вызов падает с
  `byokKeyFailed`, редакция получает событие `byok.key.failed` (SSE-топик `office:{id}`, одно на подключение
  за окно дедупликации).
- **Промпты:** в работу идёт только утверждённая `PromptVersion`; у промпта редакции без утверждённой версии
  берётся платформенный; нет утверждённой — `PromptNotApprovedException`.
- **Вызовы:** два повтора при временных ошибках (2 с, 8 с), один repair-запрос при неверном структурированном
  ответе, `UsageRecord` на каждую попытку, текстов в логах нет.
- **Потоки** (только писатель и чат): токены повторяются для поздних подписчиков, `cancel()` сохраняет частичный
  текст, один `UsageRecord` на поток (usage провайдера или оценка с `estimated=true`), общий дедлайн 10 минут,
  повторов внутри шлюза нет. `LlmStream.interrupted()` сообщает, что ответ оборван отменой.
- **Квота:** `QuotaHook` в MVP всегда разрешает.
- **LlmTrace:** полный запрос и ответ на попытку, только при включённом `OfficeSettings.llmTraceEnabled`
  (по умолчанию выкл., меняет только админ платформы), удаляется через 14 дней.

## Настройка

| Свойство | По умолчанию | Назначение |
| --- | --- | --- |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` → `digitilius.llm.encryption-password` | dev-значение | Шифрует API-ключи; в профиле `prod` не короче 32 символов |
| `digitilius.llm.retry.max-attempts` | `1` | Повторы на уровне аддона (свои повторы делает шлюз) |
| `digitilius.llm.timeout.read` | `120s` | Таймаут чтения аддона |
| `editorial.llm.retry.backoffs` | `2s,8s` | Паузы повторов шлюза |
| `editorial.llm.retry.max-retry-after` | `30s` | Верхняя граница `Retry-After` провайдера |
| `editorial.llm.stream.timeout` | `10m` | Общий дедлайн потока |
| `editorial.llm.byok-failed-event.dedupe-window` | `10m` | Одно событие `byok.key.failed` на подключение за окно |
| `EDITORIAL_LLM_TRACE_RETENTION` → `editorial.llm.trace.retention` | `14d` | Срок хранения `LlmTrace` |
| `EDITORIAL_LLM_TRACE_CLEANUP_INTERVAL` → `editorial.llm.trace.cleanup-interval` | `6h` | Период задачи очистки |

### Подключения

- **Платформенные подключения** (`office = null`) и любые подключения редакций: экран админки «Подключения к
  моделям» (только админ платформы). Поле ключа только на запись; пустое поле оставляет прежний ключ.
- **BYOK редакции:** редактор работает через `GET/PUT /api/v1/offices/{id}/model-connection`. Ключ только на запись,
  в ответе маска; при нескольких строках текущее — самое новое активное подключение редакции.

### Промпты

Экран «Промпты»: черновик → на ревью → утверждена → выведена. Текст, модель и параметры неизменяемы после ревью;
утверждение выводит прежнюю утверждённую версию; ревьюер = автор — только предупреждение; отклонение переводит
версию в «выведена» с обязательным комментарием (правка = новый черновик). При каждом старте приложения
`PlatformCheckPromptSeeder` обеспечивает четыре платформенных промпта проверок с одной утверждённой v1, если в БД
ещё нет версий (см. часть 2). Не зависит от `editorial.seed.enabled` и никогда не перезаписывает существующие версии.
Рабочий процесс промптов редакции на экране «Промпты» без изменений.

## Как проверить

```bash
cd backend
GITHUB_ACTOR=<ваш пользователь GitHub> ./gradlew test --tests '*llm.*' --tests '*PromptVersion*' \
  --tests '*LlmTrace*' --tests '*ModelConnection*' --tests '*ByokKeyFailed*' --tests '*AdminScreensAccessTest'
./gradlew spotlessCheck
```

Полный барьер: CI `./gradlew build` на PR.

## Открытые пункты

Подробности — в [`questions.md`](questions.md) (question-2 … question-5).

- REST берёт новейшее активное подключение редакции, резолвер — старейшее подходящее.
- `ModelHint` `CHEAP`/`STRONG` пока не сопоставлен моделям (подсказка проваливается к модели промпта/подключения).
- Нет резервного платформенного подключения при отказе платформенного ключа.
- Таймаут чтения аддона (120 с) короче дедлайна потока шлюза (10 мин).
- «Проверить подключение» на экране админки (в аддоне есть `ping`) не подключено.
- `dataLeavesRussia`: все текущие провайдеры аддона считаются зарубежными.
- Вне трека 4: SSE-релей `chat.delta`, `AuditQuota`, `CheckRun.promptVersions`, `ChatMessage.promptVersion`.

## Чек-лист PR (implementation plan §7)

- **Шаг плана:** трек 4, подзадача 4.8 ([#258](https://github.com/digitilius/editorial-lab/issues/258)).
- **Closes:** [#258](https://github.com/digitilius/editorial-lab/issues/258); родитель #249 закрывается отдельно.
- **Контракт / БД / BPMN:** в этом PR без изменений (только документация).
- **Данные:** только синтетические.

## Часть 2: LLM-блоки проверок (родитель [#293](https://github.com/digitilius/editorial-lab/issues/293))

Спеки: [`architecture/contracts/check-block.md`](architecture/contracts/check-block.md), [`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md), [`model/states-and-checks.md`](model/states-and-checks.md), [`architecture/check-orchestration.md`](architecture/check-orchestration.md). Родитель [#293](https://github.com/digitilius/editorial-lab/issues/293) закрывается после слияния подзадачи **4.16** ([#301](https://github.com/digitilius/editorial-lab/issues/301)).

### Статус (2026-12-21)

Подзадачи **4.9–4.15** влиты в `main`; **4.16** — этот PR (`Closes #301`).

| Шаг | Задача | Название | PR |
| --- | --- | --- | --- |
| 4.9 | [#294](https://github.com/digitilius/editorial-lab/issues/294) | Поддержка LLM-блоков в движке проверок | [#302](https://github.com/digitilius/editorial-lab/pull/302) |
| 4.10 | [#295](https://github.com/digitilius/editorial-lab/issues/295) | Общая база LLM-блоков проверок | [#303](https://github.com/digitilius/editorial-lab/pull/303) |
| 4.11 | [#296](https://github.com/digitilius/editorial-lab/issues/296) | Идемпотентный сидер платформенных промптов при старте | [#304](https://github.com/digitilius/editorial-lab/pull/304) |
| 4.12 | [#297](https://github.com/digitilius/editorial-lab/issues/297) | Блок `style.stamps` | [#305](https://github.com/digitilius/editorial-lab/pull/305) |
| 4.13 | [#298](https://github.com/digitilius/editorial-lab/issues/298) | Блок `requirements.coverage` | [#306](https://github.com/digitilius/editorial-lab/pull/306) |
| 4.14 | [#299](https://github.com/digitilius/editorial-lab/issues/299) | Блок `facts.sources` | [#307](https://github.com/digitilius/editorial-lab/pull/307) |
| 4.15 | [#300](https://github.com/digitilius/editorial-lab/issues/300) | Сквозной приёмочный тест LLM-блоков | [#308](https://github.com/digitilius/editorial-lab/pull/308) |
| 4.16 | [#301](https://github.com/digitilius/editorial-lab/issues/301) | Документация и статус LLM-блоков проверок | этот PR |

### Три блока

| id блока | Тип проверки | Движок | Волна | Промпты | Примечания |
| --- | --- | --- | --- | --- | --- |
| `style.stamps` | style | HYBRID (подсказки из `checks/stamps/ru.txt` + LLM) | 1 | `check.style_stamps` | Находки: `style`, **рекомендация**; не блокирует «Готов к выпуску». |
| `requirements.coverage` | requirements | LLM | 2 | `check.requirements` | Нет `requirementsText` → `skipped_no_input`. Находки: `requirement`, **обязательные** для `partly` / `not_met`; `met` только в отчёте. |
| `facts.sources` | facts | LLM | 2 | `check.facts_inventory`, `check.facts_sources` | Два шага: инвентарь, затем верификация. Нет пригодных источников (D2) → только инвентарь в отчёте, без находок. Находки: `LIKELY_FALSE` **обязательные**, `UNVERIFIED` **рекомендации**; `confirmed_source` только в отчёте. |

Общая реализация: пакет `com.digitilius.editoriallab.checks.llm` (`LlmCheckSupport`, `LlmFindingDraftSupport`, …), JSON Schema в `backend/src/main/resources/checks/schemas/`, тексты промптов в `backend/src/main/resources/checks/prompts/`. Вызовы LLM через `BlockContext.callContext()` для `LlmGateway` (`office`, `article`, `run`, `blockId`, членство инициатора при наличии, `purpose=CHECK`). Ошибки шлюза — `LlmCheckExceptionMapper` (`connectionNotConfigured`, квота, неверный структурированный ответ, временные/BYOK/контекст и др.).

### Настройка

| Свойство | По умолчанию (`application.properties`) | Назначение |
| --- | --- | --- |
| `editorial-lab.checks.style.stamps.enabled` | `true` | Регистрирует `style.stamps` (`false` в тестовом профиле). |
| `editorial-lab.checks.style.stamps.max-batch-chars` | `6000` | Размер батча для LLM-вызовов HYBRID за прогон. |
| `editorial-lab.checks.style.stamps.max-llm-calls-per-run` | `32` | Жёсткий лимит; превышение — провал блока. |
| `editorial-lab.checks.requirements.coverage.enabled` | `true` | Регистрирует `requirements.coverage` (`false` в тестах). |
| `editorial-lab.checks.facts.sources.enabled` | `true` | Регистрирует `facts.sources` (`false` в тестах). |

Вызовы моделей из проверок передают `ModelHint.DEFAULT` (`TODO(question-3)` в `LlmCheckSupport`; `TODO(question)` в `ModelSelector.mapHint` — см. [`questions.md`](questions.md), question-3).

### Сидирование платформенных промптов (D4)

На `ApplicationReadyEvent` `PlatformCheckPromptSeeder` обеспечивает промпты `check.style_stamps`, `check.requirements`, `check.facts_inventory`, `check.facts_sources`: создаёт строку `Prompt`, если её нет, добавляет **одну** `APPROVED` v1 из classpath `.md`, когда **нет** версий (`author` null, `model` null), во всех Spring-профилях, включая CI. Не перезаписывает существующие версии; наборы плейсхолдеров зафиксированы в `PlatformCheckPromptCatalog` (`blocks`/`stamps`, `requirements`/`text`, `blocks`, `claims`/`sources`).

### Поведение без подключения к модели (D1)

Если резолвер возвращает `connectionNotConfigured`, блок падает с понятным `error` в отчёте блока (не молчаливый пропуск). **Волна 1:** провал `style.stamps` оставляет прогон `STYLE` **done**, если `style.repeats` и `style.long-sentences` успешны. **Волна 2:** провал прогона `requirements` или `facts` — **failed** и держит «Готов к выпуску», пока **редактор** не сделает override с обязательной причиной (`Step415LlmChecksAcceptanceApiTest`). OpenAPI не меняем.

Пропуск на уровне блока (не подключение): `skipped_no_input` / `skipped_no_prompt` в JSON отчёта; финализация считает их терминальными не-провалами. Внутренний успех блока `ok` в REST — `done`. Все блоки пропущены ⇒ прогон **done**.

### Решения (2026-12-21, родитель #293)

1. **D1** — Нет подключения — провал блока; провал волны 2 держит готовность, пока редактор не сделает override; провал `style.stamps` в волне 1 не роняет прогон STYLE (`done`); OpenAPI без изменений.
2. **D2** — Шов `SourceDocTextProvider`; в продакшене пусто до `SourceDocument` (трек 6); `facts.sources` без источников — только инвентарь; подставной провайдер в тестах; веб-поиск не делаем.
3. **D3** — везде `ModelHint.DEFAULT`; question-3 открыт.
4. **D4** — промпты и JSON Schema в ресурсах; идемпотентный `PlatformCheckPromptSeeder` как выше.

### Как проверить

Приёмка LLM-блоков: `com.digitilius.editoriallab.api.Step415LlmChecksAcceptanceApiTest` (без Docker, без Testcontainers). Приёмка трека 5 `Step5AcceptanceIntegrationTest` не менялась и по-прежнему на Docker (только CI).

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.api.Step415LlmChecksAcceptanceApiTest'
./gradlew test --tests '*Step49*' --tests '*Step410*' --tests '*Step412*' --tests '*Step413*' --tests '*Step414*'
./gradlew test --tests 'com.digitilius.editoriallab.checks.llm.PlatformCheckPromptSeederIntegrationTest'
./gradlew spotlessCheck
```

Регрессия шлюза (часть 1):

```bash
GITHUB_ACTOR=<ваш пользователь GitHub> ./gradlew test --tests '*llm.*' --tests '*PromptVersion*' \
  --tests '*LlmTrace*' --tests '*ModelConnection*' --tests '*ByokKeyFailed*' --tests '*AdminScreensAccessTest'
```

Полный барьер: CI `./gradlew build` на PR.

### Открытые пункты (часть 2)

- **question-3:** сопоставление моделей `CHEAP` / `STRONG` (`questions.md`).
- **Трек 6:** `SourceDocument` и реальный `SourceDocTextProvider` для верификации `facts.sources`.
- **Большие входы:** `style.stamps` батчит по `max-batch-chars` и ограничивает число вызовов LLM; общей стратегии чанкинга за этими лимитами в документации нет.
- **Вне объёма:** веб-поиск в фактах, риски, сигнал ИИ ур. 2 (без изменений).

### Чек-лист PR (implementation plan §7)

- **Шаг плана:** трек 4, подзадача 4.16 ([#301](https://github.com/digitilius/editorial-lab/issues/301)); закрывает родителя [#293](https://github.com/digitilius/editorial-lab/issues/293) после слияния с 4.9–4.15.
- **Closes:** [#301](https://github.com/digitilius/editorial-lab/issues/301).
- **Контракт / БД / BPMN:** нет.
- **Данные:** только синтетические (фикстура приёмки `step415-llm-acceptance.json`).
