# Контракт 3. Блок проверки (CheckBlock), MVP

Статус: 2026-11-03, контракт принят (все 10 решений ниже). Основа: `../check-orchestration.md`, `../modules.md` (модули 4, 5, 6), `anchor.md`, `document-schema.md`, `llm-gateway.md`, `../../model/states-and-checks.md` («Состав проверок MVP», «Переход → блокирующие находки»), `../../model/entities.md` (`CheckRun`, `CheckJob`, `Finding`, `PromptVersion`).

## Роли
- **Движок** (модуль 4): берёт логические `CheckJob` из очереди db-scheduler (`scheduled_tasks`), собирает вход, вызывает блок, валидирует выход, пишет находки, якоря, `CheckRun.report`, метрики, событие `run.finished`.
- **Блок** — Spring-бин, реализующий `CheckBlock`. Чистая функция «вход → результат»: ничего не пишет в БД, не шлёт события, не меняет документ. LLM — только через `LlmGateway`.
- Один `CheckRun` = один `CheckType` = один или несколько блоков этого типа (например, `style` = повторы + длинные предложения + штампы). Отчёт прогона — сумма отчётов блоков.

## Интерфейс (набросок)
```java
public interface CheckBlock {
    BlockDescriptor descriptor();                 // статическое описание, см. ниже
    BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException;
}

public record BlockDescriptor(
    String id,                 // "style.repeats" — стабильный, пишется в отчёт
    CheckType checkType,       // typography | glossary | style | requirements | facts | …
    Engine engine,             // DETERMINISTIC | LLM | HYBRID
    Scope scope,               // BLOCK | DOCUMENT
    int version,               // версия логики блока; меняется → кэш недействителен
    Set<String> promptCodes,   // для LLM: коды Prompt, напр. "check.style_stamps"
    Duration timeout,
    boolean autoFixCapable) {}

public record CheckInput(
    UUID runId, UUID articleId, UUID officeId, UUID versionId, int versionNumber,
    List<TextBlock> blocks,            // все текстовые блоки версии в порядке документа
    Set<String> changedBlockIds,       // пусто = полный прогон
    String plainText, Map<String, Range> blockRanges,
    OfficeRules rules,                 // typographyRules, словари (glossary/styleguide/stopwords), память «не показывать»
    String requirementsText,           // Article.requirementsText, может быть null
    List<SourceDocText> sources,       // SourceDocument (для facts), может быть пустым
    PlatformProfile platform,          // заглушка MVP: id, name; образцы и пороги — позже
    Map<String, PromptVersionRef> prompts) {}   // только APPROVED, по promptCodes

public record TextBlock(String blockId, String type, String text) {}  // text = blockText (document-schema.md)

public record BlockResult(
    List<FindingDraft> findings,
    Map<String, Object> report,        // уходит в CheckRun.report[blockId-описателя]
    Map<String, Number> metrics) {}    // напр. sentences, longSentences, avgLen, ms

public record FindingDraft(
    FindingType type, FindingSeverity severity,
    String title, String explanation,
    List<AnchorDraft> anchors,         // [] = на весь документ
    Suggestion suggestion,             // replace / null
    boolean autoFix,
    String fingerprint,                // стабильный ключ для памяти и дедупликации
    ClaimStatus claimStatus,           // для facts
    String requirementQuote,           // для requirements
    List<SourceRef> sources) {}

public sealed interface AnchorDraft {
    record ByOffsets(String blockId, int start, int end) implements AnchorDraft {}  // детерминированные
    record ByQuote(String blockId, String quote) implements AnchorDraft {}          // LLM; смещения считает движок
}

public interface BlockContext {
    LlmGateway llm();                  // вызовы через callContext()
    CallContext callContext();         // office, article, run, blockId, membership, purpose=CHECK — для LlmGateway
    Clock clock();
    boolean cancelled();               // таймаут / отмена прогона — блок проверяет между шагами
    Logger log();
}
```

Реализация `BlockContext` — движок (`DefaultBlockContext`).

Токены блок не считает: их пишет `LlmGateway` в `UsageRecord` с `runId` и `blockId` (`llm-gateway.md`).

## Детерминированные и LLM-блоки
| | DETERMINISTIC | LLM / HYBRID |
|---|---|---|
| Где | модуль 5, без сети | модуль 4/6, через `LlmGateway` |
| Якоря | `ByOffsets` | `ByQuote` (+ `blockId`); движок ищет цитату (`anchor.md`) |
| Повторяемость | одинаковый вход → одинаковый выход | нет; кэш по хэшу блока + `promptVersion` + модели |
| Промпты | нет | только `APPROVED` `PromptVersion`; нет утверждённой — блок не запускается, `SKIPPED_NO_PROMPT` |
| Стоимость | 0 | токены в учёт; квоту проверяет движок до прогона |

#### Пропуски и статусы блоков в отчёте (2026-12-21)

- В `CheckRun.report` у блока: `ok` | `failed` | `skipped_no_prompt` | `skipped_no_input` (в REST — `done`, `failed`, те же skip-коды).
- `skipped_no_prompt` — нет утверждённой версии промпта для офиса (движок до вызова блока).
- `skipped_no_input` — блок сам сигнализирует `BlockSkipException` (нет требований, нет текста и т.п.).
- Финализация прогона: все блоки терминальны; прогон `done`, если есть хотя бы один `ok` **или** нет ни одного `failed` (все пропущены — тоже `done`). Есть `failed` и нет `ok` — прогон `failed`.
- Отсутствие подключения к модели (`connectionNotConfigured` из шлюза) — **не** пропуск: блок `failed` с текстом ошибки (`LlmCheckExceptionMapper`).

## BLOCK и DOCUMENT
- `BLOCK` — блок смотрит каждый текстовый блок отдельно (с соседями для контекста). При `changedBlockIds ≠ ∅` движок даёт полный `blocks`, но блок обязан отдавать находки **только** по изменённым; находки по неизменённым переносятся с прошлого прогона (`../check-orchestration.md`).
- `DOCUMENT` — весь текст целиком (требования, факты по источникам). Всегда полный прогон, `changedBlockIds` игнорируется.
- Блоки с контекстом соседей (повторы) — `BLOCK`, но движок расширяет `changedBlockIds` на ±1 блок.

## Идемпотентность и дедупликация
- Ключ задания: `(runId, blockDescriptor.id)`. Повтор задания после сбоя перезаписывает результаты этого блока в прогоне целиком (delete + insert в одной транзакции).
- `fingerprint` находки = `blockDescriptor.id` + тип правила + нормализованная цитата (без смещений). По нему: память «больше не показывать» (движок фильтрует до записи), перенос решений человека на ту же находку в новом прогоне.
- Кэш LLM-результатов: ключ `(blockDescriptor.id, version, promptVersionId, model, sha256(blockText или plainText))`.

## Таймауты, повторы, ошибки
- Таймаут на блок — в дескрипторе (детерминированные 30 с, LLM 5 мин); общий на прогон — 15 мин (совпадает с таймером волны 1 в BPMN).
- Исключения:
| Исключение | Смысл | Движок |
|---|---|---|
| `TransientCheckException` | сеть, 429, 5xx модели, таймаут модели | повтор: 3 попытки, 10 с → 60 с → 5 мин; учёт попыток — **`consecutive_failures`** в строке `scheduled_tasks` (задержки — политика движка / db-scheduler, не отдельная колонка) |
| `QuotaExceededException` | из шлюза | без повтора, прогон `failed`, причина «квота» |
| `InvalidOutputException` | ответ модели не прошёл схему после ремонта | 1 повтор, затем `failed` блока |
| `CheckBlockException` (прочее) | ошибка логики | без повтора, `failed`, стек в лог |
- Частичный успех: прогон `done`, если хотя бы один блок прошёл; упавшие блоки — в `report.blocks[id].status = failed`. Для перехода «Готов к выпуску» упавший блок = упавший прогон (держит, `../../model/states-and-checks.md`).
- Валидация выхода движком: якорь в границах, `quote` совпадает; тип и важность — из enum; невалидная находка отбрасывается с метрикой `droppedFindings`, не валит прогон.

## Регистрация и настройки
- Блоки — Spring-бины; движок собирает `Map<CheckType, List<CheckBlock>>` при старте. Дубликат `id` — ошибка старта.
- Включение: `OfficeSettings.enabledChecks` (по `CheckType`), по умолчанию — состав MVP. Параметры блока (пороги) — `application.yml` с префиксом `editorial-lab.checks.<id>.*`; в MVP редакция пороги не меняет.
- Новый блок = бин + id + (для LLM) `Prompt` с утверждённой версией + строка в таблице ниже.

## Блоки MVP (`../../model/states-and-checks.md`, «Состав проверок MVP»)
| id | CheckType | Engine | Scope | Волна | Выход (FindingType, важность по умолчанию) | Промпт |
|---|---|---|---|---|---|---|
| `typography.rules` | typography | DETERMINISTIC | BLOCK | 1 | typography, mandatory, autoFix | — |
| `glossary.dictionary` | glossary | DETERMINISTIC | BLOCK | 1 | glossary, mandatory, autoFix для однозначных | — |
| `style.repeats` | style | DETERMINISTIC | BLOCK (±1) | 1 | style, advisory | — |
| `style.long-sentences` | style | DETERMINISTIC | BLOCK | 1 | style, advisory | — |
| `style.stamps` | style | HYBRID (словарь + LLM) | BLOCK | 1 | style, advisory (сигнал ИИ, уровень 1) | `check.style_stamps` |
| `requirements.coverage` | requirements | LLM | DOCUMENT | 2 | requirement, mandatory; пункты — в `report` | `check.requirements` |
| `facts.sources` | facts | LLM | DOCUMENT | 2 | fact: LIKELY_FALSE — mandatory, UNVERIFIED — advisory; все утверждения с ClaimStatus — в `report` | `check.facts_inventory`, `check.facts_sources` |
Нет требований — `requirements.coverage` не запускается (`SKIPPED_NO_INPUT`). Нет источников — `facts.sources` даёт только инвентарь утверждений в `report`, находок нет.

**Волна 1 и `style.stamps` (2026-12-21).** Блок в волне 1; при провале только штампов остальные блоки типа `style` могут завершиться `ok`, прогон `CheckType.STYLE` остаётся `done` (решение D1).

**Источники для фактов (2026-12-21, D2).** Поле `CheckInput.sources` заполняет движок через SPI `SourceDocTextProvider` (пакет `checks.input`). До трека 6 (`SourceDocument`) продакшен-реализация возвращает пустой список: `facts.sources` выполняет только инвентарь в `report`, шаг верификации и находки по источникам не запускаются. Веб-поиск не используется.

## Решения (2026-11-03, рекомендации приняты)
1. Один CheckRun на CheckType или на блок → **решено:** на CheckType; блоки — разделы отчёта.
2. Кто пишет в БД → **решено:** только движок; блок — чистая функция.
3. Частичный провал прогона → **решено:** прогон `done` с упавшими блоками в отчёте; для перехода «Готов к выпуску» упавший блок держит.
4. Повторы → **решено:** 3 попытки с паузами 10 с / 60 с / 5 мин только для временных ошибок.
5. Таймауты → **решено:** 30 с детерминированные, 5 мин LLM, 15 мин на прогон.
6. Кэш LLM → **решено:** по хэшу текста + версия блока + версия промпта + модель; детерминированные не кэшировать.
7. Расширение изменённых блоков для повторов → **решено:** ±1 соседний блок.
8. Память «не показывать» → **решено:** фильтрует движок по `fingerprint` до записи.
9. Пороги блоков → **решено:** в конфиге приложения, редакция в MVP не меняет.
10. Профиль площадки → **решено:** заглушка `PlatformProfile(id, name)`; поля — когда дойдём до сигнала ИИ ур. 2.
