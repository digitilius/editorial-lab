# Трек 4: LLM-шлюз — статус и приёмка

[English version](track-4-status.md)

Родительская задача [#249](https://github.com/digitilius/editorial-lab/issues/249) — LLM-шлюз Editorial Lab
поверх Jmix-аддона [`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection).
Контракт — [`architecture/contracts/llm-gateway.md`](architecture/contracts/llm-gateway.md). Подзадача
**4.8** ([#258](https://github.com/digitilius/editorial-lab/issues/258)) добавляет эту страницу (`Closes #258`);
родитель закрывается отдельно.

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
версию в «выведена» с обязательным комментарием (правка = новый черновик). Локальный сид (`editorial.seed.enabled`)
создаёт платформенный промпт `check.style_stamps` с одной утверждённой синтетической версией.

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
- Вне трека 4: SSE-релей `chat.delta`, `AuditQuota`, `CheckRun.promptVersions`, `ChatMessage.promptVersion`,
  перевод исключений шлюза в исключения движка проверок, сами LLM-блоки проверок.

## Чек-лист PR (implementation plan §7)

- **Шаг плана:** трек 4, подзадача 4.8 ([#258](https://github.com/digitilius/editorial-lab/issues/258)).
- **Closes:** [#258](https://github.com/digitilius/editorial-lab/issues/258); родитель #249 закрывается отдельно.
- **Контракт / БД / BPMN:** в этом PR без изменений (только документация).
- **Данные:** только синтетические.
