# Трек 7: админка и BPMN-редактор — статус и приёмка

[English version](track-7-status.md)

Родительская задача [#357](https://github.com/digitilius/editorial-lab/issues/357): экраны Jmix для платформы и встроенный BPMN-редактор процесса. Подзадачи **7.0–7.16** влиты; подзадача **7.17**
([#375](https://github.com/digitilius/editorial-lab/issues/375)) добавляет эту страницу (`Closes #375`). Трек 7 завершён после слияния **7.17**; родитель **#357** закрывает координатор отдельно, без `Closes #357` в этом PR.

## Статус (2026-12-23)

| Шаг | Задача | PR | Кратко |
| --- | --- | --- | --- |
| 7.0 | [#358](https://github.com/digitilius/editorial-lab/issues/358) | [#376](https://github.com/digitilius/editorial-lab/pull/376) | Контракты и решения (D1–D3) |
| 7.1 | [#359](https://github.com/digitilius/editorial-lab/issues/359) | [#377](https://github.com/digitilius/editorial-lab/pull/377) | Пакет `flowable-bpmn-editor` / сборка Docker |
| 7.2 | [#360](https://github.com/digitilius/editorial-lab/issues/360) | [#378](https://github.com/digitilius/editorial-lab/pull/378) | Vaadin-обёртка и экран «Процессы» |
| 7.3 | [#361](https://github.com/digitilius/editorial-lab/issues/361) | [#379](https://github.com/digitilius/editorial-lab/pull/379) | Панель инструментов редактора |
| 7.4 | [#362](https://github.com/digitilius/editorial-lab/issues/362) | [#380](https://github.com/digitilius/editorial-lab/pull/380) | `ProcessDefinition` / `ProcessVersion` и сид v1 |
| 7.5 | [#363](https://github.com/digitilius/editorial-lab/issues/363) | [#381](https://github.com/digitilius/editorial-lab/pull/381) | Оргмодель: moddle `editlab` и «Исполнитель» |
| 7.6 | [#364](https://github.com/digitilius/editorial-lab/issues/364) | [#382](https://github.com/digitilius/editorial-lab/pull/382) | Оргмодель: providers, cleanup, подписи RU |
| 7.7 | [#365](https://github.com/digitilius/editorial-lab/issues/365) | [#383](https://github.com/digitilius/editorial-lab/pull/383) | Серверная валидация BPMN |
| 7.8 | [#366](https://github.com/digitilius/editorial-lab/issues/366) | [#384](https://github.com/digitilius/editorial-lab/pull/384) | UI списка процессов и истории версий |
| 7.9 | [#367](https://github.com/digitilius/editorial-lab/issues/367) | [#385](https://github.com/digitilius/editorial-lab/pull/385) | Деплой из админки и защита `ProcessDeployer` |
| 7.10 | [#368](https://github.com/digitilius/editorial-lab/issues/368) | [#386](https://github.com/digitilius/editorial-lab/pull/386) | Экран расхода (`UsageRecord`) |
| 7.11 | [#369](https://github.com/digitilius/editorial-lab/issues/369) | [#387](https://github.com/digitilius/editorial-lab/pull/387) | Карточка редакции: лимит и вкладка расхода |
| 7.12 | [#370](https://github.com/digitilius/editorial-lab/issues/370) | [#388](https://github.com/digitilius/editorial-lab/pull/388) | «Проверить подключение» на подключениях LLM |
| 7.13 | [#371](https://github.com/digitilius/editorial-lab/issues/371) | [#389](https://github.com/digitilius/editorial-lab/pull/389) | Diff версий промпта и использование |
| 7.14 | [#372](https://github.com/digitilius/editorial-lab/issues/372) | [#390](https://github.com/digitilius/editorial-lab/pull/390) | Прогоны и очередь с перезапуском |
| 7.15 | [#373](https://github.com/digitilius/editorial-lab/issues/373) | [#391](https://github.com/digitilius/editorial-lab/pull/391) | Материалы (только чтение) |
| 7.16 | [#374](https://github.com/digitilius/editorial-lab/issues/374) | [#392](https://github.com/digitilius/editorial-lab/pull/392) | Приёмка (`Step7AcceptanceIntegrationTest`) и правки UI |
| 7.17 | [#375](https://github.com/digitilius/editorial-lab/issues/375) | этот PR | Документация и статус |

## Принятые решения (Станислав, 2026-12-23)

Сжато по шагу **7.0** в [журнале «Решения»](README.md#решения) и [`architecture/admin-ui.md`](architecture/admin-ui.md) §«Трек 7» — без полного дублирования журнала.

- **D1** — Источник истины BPMN в БД; сид classpath = версия 1; проверка → деплой прошедшей валидацию версии во **все редакции**; `ProcessDeployer` опирается на `ProcessDefinition.deployedVersion`, а не на устаревший classpath; один платформенный процесс `mvpArticleCycle`; отдельные определения по редакциям и ACL редактора — **отложены**.
- **D2** — Тонкая оргмодель: `editlab:executor` → assignee/candidateGroups Flowable; без сущностей пулов; runtime без изменений; round-trip сохраняет неизвестные `editlab:*`.
- **D3** — Операционная админка: экран расхода, лимит/вкладка редакции, проверка LLM, diff/использование промпта, перезапуск прогонов/очереди, материалы только чтение; **отложено:** enforcement ₽, настройка Entity Log, платформенные стартовые справочники.

## Что сделано

1. **Редактор (7.1–7.3)** — Vendored `@digitilius/flowable-bpmn-editor`, Vaadin `FlowableBpmnEditor`, панель инструментов, маршрут «Процессы» только для admin.
2. **Хранение и сид (7.4)** — `ProcessDefinition` / `ProcessVersion`, неизменяемые версии XML, сид v1 из `backend/src/main/resources/processes/article-cycle.bpmn`.
3. **Оргмодель (7.5–7.6)** — moddle `editlab`, свойство исполнителя, маппинг Flowable, русские подписи UI.
4. **Валидация (7.7)** — `ArticleCycleBpmnValidator`, `validationResult`, статус `validated`.
5. **UI версий (7.8)** — Список, история, действия проверить/деплой.
6. **Деплой и старт (7.9)** — `ProcessVersionDeployService` во все редакции; `ProcessDeployer.resolveTarget()` по развёрнутой версии из БД; приёмка доказывает, что перезапуск не откатывает админский деплой.
7. **Операционные экраны (7.10–7.15)** — Расход; `monthlyLimitRub` и вкладка расхода на карточке редакции; проверка подключения LLM; diff промпта / где использовалась; `CheckRunListView` — перезапуск прогона и задания очереди; материалы только чтение.
8. **Приёмка и исправления (7.16)** — `Step7AcceptanceIntegrationTest` (реальный Flowable через Testcontainers); `ProcessesViewUiTest`, `LegacyAdminViewsOpenUiTest`, `AdminScreensAccessTest` (в т.ч. `editlab_User.list` / detail). Исправления: удалён неподдерживаемый `<messageBundle/>` (процессы, список редакций, LLM traces, диалог приглашения); у data loader в `ProcessesView` — `target = Target.DATA_LOADER`.

### Отложено (за пределами 7.0–7.17)

**Enforcement** квоты ₽; настройка аддона Entity Log для аудита; экран платформенных стартовых справочников; отдельное BPMN и ACL редактора по редакции (D1). Отдельный экран **«Квоты»** ([`admin-ui.md`](architecture/admin-ui.md) §6) не входит в трек 7. **«Снять блокировку»** в очереди (сброс устаревшего `picked` / блокировки воркера) — **отложено**; в **7.14** реализовано только **«Перезапустить»** (`CheckRunAdminService.retryQueueJob` переносит незанятую сбойную строку на текущее время и обнуляет `consecutive_failures`; занятое задание отклоняется).

## Приёмка

Трек 7 принят, если админ загружает платформенный BPMN, редактирует (невалидный и валидный случаи), проверяет, сохраняет, деплоит, и перезапуск не подменяет админский деплой сидом classpath; новый материал идёт по развёрнутому BPMN. В CI — Docker и Testcontainers; без Docker класс приёмки пропускается.

- `com.digitilius.editoriallab.process.Step7AcceptanceIntegrationTest` — расширяет `AbstractEngineIntegrationTest`.
- Приёмка треков 5 и 6 по-прежнему актуальна.

## Как проверить

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step7AcceptanceIntegrationTest'
```

- Прочитать эту страницу и [английскую версию](track-7-status.md); проверить ссылки на задачи/PR, [журнал «Решения»](README.md#решения), [`architecture/admin-ui.md`](architecture/admin-ui.md), [`implementation-plan.md`](implementation-plan.md).
- Опциональный ручной смоук: compose по [deploy/README.ru.md](../deploy/README.ru.md), Jmix admin → Процессы, Расход, прогоны и т.д.

## Известные ограничения

- **`api/openapi.yaml` и файлы BPMN-контракта на треке 7 не менялись.**
- **Перезапуск очереди и разблокировка:** реализовано только **«Перезапустить»** для сбойных прогонов и подходящих строк очереди; **«Снять блокировку»** для задания с устаревшим `picked` — **отложено** (текст дизайна в [`admin-ui.md`](architecture/admin-ui.md) §8).
- **₽:** отображение и поля лимита без автоматической блокировки LLM (D3).
- **Исправления дефектов 7.16** перечислены выше как доставленные в 7.16, не как открытая работа.

## Чеклист PR (план реализации §7)

- **Шаг плана:** трек 7, подзадача 7.17 ([#375](https://github.com/digitilius/editorial-lab/issues/375)).
- **Closes:** только [#375](https://github.com/digitilius/editorial-lab/issues/375) (родитель **#357** закрывает координатор после слияния).
- **Контракт / БД / BPMN:** без изменений.
- **Проверка:** страницы статуса (EN/RU); кликабельность ссылок; `Step7AcceptanceIntegrationTest` в CI без изменений.
- **Отметка:** только документация; двуязычная пара в одном PR.
