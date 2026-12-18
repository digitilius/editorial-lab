# Трек 3: движок проверок — статус волны 1 и приёмка

[English version](track-3-status.md)

Родительская задача [#181](https://github.com/digitilius/editorial-lab/issues/181) охватывает весь
трек 3 (движок проверок). На этой странице зафиксирована **волна 1** (детерминированные блоки, без
LLM) и приёмка подзадачи **3.19**
([#199](https://github.com/digitilius/editorial-lab/issues/199)) по API. Родительская #181 остаётся
открытой, пока её явно не закроют.

## Статус (2026-12-18)

Подзадачи 3.1–3.18 смержены; **3.19**
([#199](https://github.com/digitilius/editorial-lab/issues/199)) добавляет приёмочный тест волны 1 и
этот документ в текущем PR (`Closes #199`).

| Шаг | Issue | Название |
| --- | --- | --- |
| 3.1 | [#182](https://github.com/digitilius/editorial-lab/issues/182) | Сущность CheckRun |
| 3.2 | [#183](https://github.com/digitilius/editorial-lab/issues/183) | Finding, Anchor и Source |
| 3.3 | [#184](https://github.com/digitilius/editorial-lab/issues/184) | Discussion и EditorialMemory |
| 3.4 | [#185](https://github.com/digitilius/editorial-lab/issues/185) | db-scheduler |
| 3.5 | [#95](https://github.com/digitilius/editorial-lab/issues/95) | Очистка неиспользуемых импортов |
| 3.6 | [#186](https://github.com/digitilius/editorial-lab/issues/186) | SPI CheckBlock и реестр |
| 3.7 | [#187](https://github.com/digitilius/editorial-lab/issues/187) | Вход проверок и якоря |
| 3.8 | [#188](https://github.com/digitilius/editorial-lab/issues/188) | Постановка прогонов в очередь |
| 3.9 | [#189](https://github.com/digitilius/editorial-lab/issues/189) | Воркер блоков |
| 3.10 | [#190](https://github.com/digitilius/editorial-lab/issues/190) | Переякоривание при коммите |
| 3.11 | [#191](https://github.com/digitilius/editorial-lab/issues/191) | API прогонов |
| 3.12 | [#192](https://github.com/digitilius/editorial-lab/issues/192) | API списка замечаний |
| 3.13 | [#193](https://github.com/digitilius/editorial-lab/issues/193) | Решения и память |
| 3.14 | [#194](https://github.com/digitilius/editorial-lab/issues/194) | Ручные замечания и обсуждение |
| 3.15 | [#195](https://github.com/digitilius/editorial-lab/issues/195) | Блок typography.rules |
| 3.16 | [#196](https://github.com/digitilius/editorial-lab/issues/196) | Блок glossary.dictionary |
| 3.17 | [#197](https://github.com/digitilius/editorial-lab/issues/197) | Блок style.repeats |
| 3.18 | [#198](https://github.com/digitilius/editorial-lab/issues/198) | Блок style.long-sentences |
| 3.19 | [#199](https://github.com/digitilius/editorial-lab/issues/199) | Приёмка трека 3 |

## Объём волны 1

Четыре **детерминированных** блока, три **типа проверок** (`typography`, `glossary`, `style`),
очередь через **db-scheduler** (`CheckBlockTaskNames.EXECUTE_BLOCK`), сохранение воркером и HTTP из
3.8–3.14. Без LLM-блоков (`facts`, `requirements`), без BPMN, без UI поля замечаний (трек 2).

| id блока | Тип | Назначение |
| --- | --- | --- |
| `typography.rules` | typography | Кавычки, тире/nbsp по `typographyRules` редакции |
| `glossary.dictionary` | glossary | Глоссарий, привязанный в настройках редакции |
| `style.repeats` | style | Повторы слов рядом и «слишком часто» |
| `style.long-sentences` | style | Серии длинных предложений (масштаб документа) |

### Правила по умолчанию

- **Глоссарий:** канон — `preferred` или `term`; срабатывания — `term` и `variants` без канона;
  **точная поверхностная форма**, лемматизация отложена.
- **Типографика:** по plain text блока; `autoFix` там, где задано (прямые кавычки вокруг кириллицы).
- **Повторы:** **точная форма слова**, без учёта регистра; окно 12 слов; `style.repeats` сам
  расширяет изменённые блоки на ±1 соседа (планировщик прогона — нет).
- **Длинные предложения:** длина по **числу слов**; `longMinWords = 25`, `minRunLength = 3` подряд.

## Что доказывает приёмочный тест

Класс `Track3Wave1AcceptanceApiTest` (PKCE, `OpenApiResponseValidator`, только синтетические
данные):

1. **`wave1FullRunOverHttp`** — Редактор настраивает редакцию и глоссарий; автор коммитит фикстуру
   `track3-wave1-acceptance.json`, запускает полные прогоны трёх типов; задачи в `scheduled_tasks`;
   слив через `CheckBlockJobHandler`; паспорт прогонов, детали и замечания (типографика с `autoFix`,
   глоссарий по **Kafka**, стиль).
2. **`editorDecisionsMemoryAndSuppression`** — Замечание типографики по HTTP; отпечаток из БД;
   редактор `reject` + `remember`; список памяти; повтор типографики без подавленной цитаты в open;
   автор с `remember` → `403 ROLE_REQUIRED`.
3. **`manualFindingAndDiscussionOnCheckedArticle`** — Ручной комментарий и обсуждение при уже
   существующих автоматических замечаниях.
4. **`reanchorAfterNewCommit`** — После волны 1 на v1 коммит v2 с правкой вокруг той же цитаты;
   списки по версиям показывают якорь на v1 и обновлённый `versionId` на v2.
5. **`changedBlocksScopeAfterPriorDoneRun`** — После полных прогонов на v1 меняется только абзац
   списка; scope `changed_blocks`, `blockIds` в БД; слив; стабильность замечаний на неизменённых
   блоках; повтор без правок текста — сразу `done`, `blockIds` `[]`.
6. **`permissionsSmoke`** — Чужой автор и чужая редакция `404`, без авторизации `401`, редактор видит
   замечания автора (подробности — в соседних интеграционных тестах API).

### Замечание по дизайну теста

В профиле `test` по умолчанию `db-scheduler.enabled=false`, и сбой постановки только логируется.
Приёмка включает планировщик (`polling-interval=PT1H`), чтобы `POST .../runs` писал строки в
`scheduled_tasks` без опроса в CI. Тесты читают `runId:blockDescriptorId` и вызывают
`CheckBlockJobHandler.execute(payload, 0)` — тот же вход, что у db-scheduler (с
`SystemAuthenticator`).

## Как проверить

```bash
cd backend
timeout 480 env GITHUB_ACTOR=stasmakarov ./gradlew test --tests '*Track3Wave1Acceptance*' --offline --no-daemon
./gradlew spotlessCheck
```

Полные ворота: CI `./gradlew build` на PR.

## Известные ограничения

- **Исправлено в этом PR:** блоки проверок выполняются в виртуальном потоке, который не наследует
  контекст безопасности вызывающего потока, а `ctx.cancelled()` читает статус прогона через
  `DataManager`. Раньше каждый блок первой волны падал с ошибкой «Authentication is not set», и прогон
  завершался статусом `failed`. Теперь воркер запускает блок от имени системы
  (`SystemAuthenticator.withSystem`). Это проявилось только в сквозной приёмке: прежние тесты воркера
  использовали тестовые блоки, которые не вызывают `ctx.cancelled()`.
- Содержимое с пометкой `code` не попадает в `blockText`.
- Абзацы в `blockquote` сканируются как обычный текст.
- Разбиение предложений по regex; сокращения вроде «т.д.» могут давать ложные границы.
- Крайний случай глубокой вложения для длинных предложений отложен.
- При `db-scheduler.enabled=false` сбой enqueue только в логе; в продакшене планировщик должен быть
  включён.

## Вне объёма (волна 1 / этот PR)

- LLM, проверки `facts` / `requirements`, BPMN (трек 5).
- UI поля замечаний (трек 2).
- Ручной чеклист compose (приёмка только API + движок; в тестах
  `editorial.engine.enabled=false`).

## Чеклист PR (план реализации §7)

- **Шаг плана:** трек 3, подзадача 3.19 ([#199](https://github.com/digitilius/editorial-lab/issues/199)).
- **Closes:** только [#199](https://github.com/digitilius/editorial-lab/issues/199) (не #181).
- **Проверка:** команды Gradle выше; полный CI build.
- **Контракт / БД / BPMN:** без изменений.
- **Данные:** только синтетические фикстуры и пользователи в тестах.