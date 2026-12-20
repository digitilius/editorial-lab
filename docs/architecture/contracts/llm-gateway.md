# Контракт 4. LLM-шлюз (LlmGateway), MVP

Статус: 2026-11-03, контракт принят (все 10 решений ниже). Основа: `../token-accounting.md`, `../jmix-addons.md` (`digitilius-llm-connection`, Spring AI `ChatModel`), `../modules.md` (модуль 6), `../../model/entities.md` (`ModelConnection`, `UsageRecord`, `AuditQuota`, `Prompt`, `PromptVersion`), `check-block.md`, `../../service/agent-writer.md`. Деньги — позже: цены, стоимость и квоты в ₽ не проектируем, оставлен только крючок.

## Назначение
Единственный путь к моделям для проверок, писателя и чата. Шлюз: выбирает подключение (BYOK редакции или общее), подставляет утверждённый промпт, вызывает модель, проверяет структурированный ответ по схеме, пишет учёт, применяет повторы и запасные варианты, логирует без утечки текста.

## Интерфейс (набросок)
```java
public interface LlmGateway {
    <T> LlmResult<T> call(CallContext ctx, LlmRequest<T> req) throws LlmException;   // синхронно, со схемой
    LlmStream stream(CallContext ctx, LlmRequest<String> req) throws LlmException;    // писатель/чат
}

public record CallContext(
    UUID officeId,             // обязательно — на кого расход, чей ключ
    UUID articleId,           // опц.
    UUID runId, String blockId,// для проверок
    UUID membershipId,         // кто инициировал (для агента — человек, запустивший)
    Purpose purpose,           // CHECK | WRITING | CHAT
    String correlationId) {}

public record LlmRequest<T>(
    String promptCode,                 // "check.style_stamps", "writer.draft", "chat"
    Map<String, Object> vars,          // подстановки в шаблон PromptVersion.text
    List<ChatTurn> history,            // для чата; иначе пусто
    Class<T> outputType,               // String.class — свободный текст
    JsonSchema outputSchema,           // обязательна, если outputType ≠ String
    ModelHint modelHint,               // CHEAP | DEFAULT | STRONG; null — из PromptVersion.model
    Integer maxOutputTokens) {}

public record LlmResult<T>(T value, UUID promptVersionId, UUID connectionId, String model,
                           int inputTokens, int outputTokens, boolean fromCache, Duration latency) {}

public interface LlmStream extends AutoCloseable {   // Flux<String> внутри; финальный usage — в onComplete
    Flux<String> tokens();
    Mono<LlmResult<String>> completion();
    void cancel();
    boolean interrupted();   // только Java: ответ оборван cancel() — вызывающий помечает сохранённый текст как прерванный
}

public interface QuotaHook { QuotaDecision canSpend(UUID officeId, Purpose p, boolean ownKey); } // MVP: всегда ALLOW
public interface ConnectionResolver { ModelConnection resolve(UUID officeId, Purpose p, ModelHint hint); }
public interface PromptRegistry { PromptVersion approved(String code, UUID officeId); }        // нет — PromptNotApprovedException
```

## Поток вызова
1. `PromptRegistry.approved(code, office)`: промпт редакции, иначе общий; только `APPROVED`. Нет — `PromptNotApprovedException` (блок проверки → `SKIPPED_NO_PROMPT`).
2. `ConnectionResolver.resolve`: активное подключение редакции (BYOK) → иначе `OfficeSettings.defaultModelConnection` → иначе общее платформы. Модель: `modelHint` → `PromptVersion.model` → модель подключения.
3. `QuotaHook.canSpend` — крючок. В MVP всегда разрешает; позже — квота ₽/мес на общих ключах (`../token-accounting.md`). На BYOK не применяется.
4. Вызов `ChatModel` (Spring AI) через advisor учёта; структурированный выход — JSON-режим провайдера, где есть, иначе инструкция + разбор.
5. Валидация по `outputSchema` (networknt json-schema-validator). Невалидно → один «ремонтный» запрос с текстом ошибки → снова невалидно → `InvalidOutputException`.
6. Учёт: `UsageRecord` на **каждую** попытку (включая неудачные и ремонтные): office, run, article, blockId, membership, connection, `ownKey`, `kind=tokens`, токены вход/выход, `at`, `promptVersion`, `purpose`. `costRub` — пусто (деньги позже).
7. Результат с `promptVersionId` — вызывающий пишет его в `CheckRun.promptVersions` / `ChatMessage.promptVersion` / `TextVersion.promptVersion`.

## Стриминг (писатель и чат)
- `stream()` отдаёт токены; ядро ретранслирует их фронту SSE-событием `chat.delta` в поток пользователя (`../api.md`), по завершении — `chat.message` с сохранённым `ChatMessage`.
- Usage — из финального ответа; оборванный поток — учёт по тому, что пришло (если провайдер не дал usage — оценка по токенизатору с пометкой `estimated`).
- Отмена пользователем → `cancel()`, частичный ответ сохраняется с пометкой «прерван».
- Предложенные правки агента (`proposedChange`) — не стримом, а структурированным ответом по схеме после текста.

## Ошибки, повторы, запасной путь
| Ошибка | Повтор в шлюзе | Запасной путь |
|---|---|---|
| 429 / 5xx / таймаут сети | 2 повтора, экспонента 2 с → 8 с, с учётом `Retry-After` | после исчерпания — `TransientLlmException` (движок проверок повторит задание) |
| 401/403 ключа BYOK | нет | **не** переключаться на общий ключ молча: ошибка `ByokKeyFailedException`, событие редакции; переключение — открытый вопрос (деньги) |
| 401/403 общего ключа | нет | резервное общее подключение, если настроено |
| контекст переполнен | нет | `ContextTooLongException`; блок решает (разбить по блокам) |
| невалидный JSON | 1 ремонтный запрос | `InvalidOutputException` |
| квота | нет | `QuotaExceededException` |
Таймаут вызова: 120 с синхронно, 10 мин на поток.

## Логи и приватность
- Тексты материалов, промпты с подстановками и ответы модели **не** пишутся в обычные логи. В логе: correlationId, office, purpose, promptCode/версия, модель, токены, латентность, код ошибки.
- Полный запрос/ответ — только в отладочном журнале `LlmTrace` с хранением 14 дней, включается админом на редакцию (для разбора качества промптов). По умолчанию выкл.
- Ключи — только зашифрованно (`ModelConnection.apiKeyEncrypted`), в логах — маска.
- Провайдер с хранением данных на стороне: в карточке подключения признак «данные уходят за рубеж» — показывается редакции (информирование, не блокировка).

## Решения (2026-11-03, рекомендации приняты)
1. Порядок выбора подключения → **решено:** BYOK редакции → подключение по умолчанию редакции → общее платформы.
2. Отказ ключа BYOK → **решено:** ошибка и уведомление редакции, без молчаливого перехода на общий ключ (пока деньги не решены).
3. Квота в MVP → **решено:** крючок `QuotaHook`, всегда разрешает; учёт токенов пишем.
4. Структурированный выход → **решено:** JSON Schema + валидация в шлюзе + один ремонтный запрос.
5. Учёт неудачных попыток → **решено:** да, каждая попытка — отдельный `UsageRecord`.
6. Повторы в шлюзе → **решено:** 2 быстрых повтора; длинные повторы — на уровне задания очереди.
7. Стриминг → **решено:** только писатель и чат, через SSE `chat.delta` + итоговый `chat.message`.
8. Выбор модели → **решено:** подсказка CHEAP/DEFAULT/STRONG, конкретная модель — в `PromptVersion.model` или подключении.
9. Хранение текстов запросов → **решено:** только отладочный `LlmTrace`, 14 дней, по включению админом.
10. `UsageRecord` новые поля → **решено:** `purpose`, `promptVersion`, `attempt`, `estimated`; `costRub` пусто до решения по деньгам.
