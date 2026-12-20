# Трек 5: полный цикл материала — статус и приёмка

[English version](track-5-status.md)

Родительская задача [#270](https://github.com/digitilius/editorial-lab/issues/270) — MVP-процесс материала на внешнем
движке Flowable: BPMN v2, волны проверок, выверка, выпуск, guards с override и отклонение. Подзадача **5.9**
([#280](https://github.com/digitilius/editorial-lab/issues/280)) добавляет эту страницу и
`Step5AcceptanceIntegrationTest` (`Closes #280`). Родитель **остаётся открытым**, пока не закроется **5.10**
(Flowset Control) или отсрочка не зафиксирована в журнале решений.

## Статус (2026-12-20)

| Шаг | Задача | PR | Кратко |
| --- | --- | --- | --- |
| 5.0 | [#271](https://github.com/digitilius/editorial-lab/issues/271) | [#282](https://github.com/digitilius/editorial-lab/pull/282) | Артефакт BPMN v2 и дизайн |
| 5.1 | [#272](https://github.com/digitilius/editorial-lab/issues/272) | [#283](https://github.com/digitilius/editorial-lab/pull/283) | Синхронизация дизайна процесса |
| 5.2 | [#273](https://github.com/digitilius/editorial-lab/issues/273) | [#284](https://github.com/digitilius/editorial-lab/pull/284) | External jobs в EngineClient |
| 5.3 | [#274](https://github.com/digitilius/editorial-lab/issues/274) | [#285](https://github.com/digitilius/editorial-lab/pull/285) | Деплой `article-cycle.bpmn` |
| 5.4 | [#275](https://github.com/digitilius/editorial-lab/issues/275) | [#286](https://github.com/digitilius/editorial-lab/pull/286) | Воркер external jobs |
| 5.5 | [#276](https://github.com/digitilius/editorial-lab/issues/276) | [#287](https://github.com/digitilius/editorial-lab/pull/287) | Постановка и завершение волны |
| 5.6 | [#277](https://github.com/digitilius/editorial-lab/issues/277) | [#288](https://github.com/digitilius/editorial-lab/pull/288) | `FindingGuard` |
| 5.7 | [#278](https://github.com/digitilius/editorial-lab/issues/278) | [#289](https://github.com/digitilius/editorial-lab/pull/289) | Ready, publish, override |
| 5.8 | [#279](https://github.com/digitilius/editorial-lab/issues/279) | [#290](https://github.com/digitilius/editorial-lab/pull/290) | Reject |
| 5.9 | [#280](https://github.com/digitilius/editorial-lab/issues/280) | this PR | Приёмочный тест и статус |
| 5.10 | [#281](https://github.com/digitilius/editorial-lab/issues/281) | pending | Образ Flowset Control и compose |

## Что сделано

- Исполняемый **BPMN v2** (`article-cycle.bpmn`, ключ `mvpArticleCycle`) с external `checks.enqueue` /
  `checks.expire`, пользовательскими задачами черновик → приёмка → выверка → выпуск и терминалами публикации и
  отклонения.
- **EngineClient:** acquire/complete/fail для external jobs; корреляция `runsFinished` и сообщения `rejectRequested` с
  черновика.
- **Воркер** (`ExternalJobRunner`) и `ChecksEnqueueHandler`, создающий реальные `CheckRun` на волну; в приёмке воркер
  опрашивается явно (общий контейнер движка).
- **Завершение волны** после всех прогонов; **FindingGuard** на `close-meaning` и `ready`; **override** редактора с
  причиной и payload `state.changed`; **ready** / **publish**; **reject** с черновика (сообщение) и с приёмки
  (complete задачи).
- **Приёмка:** `Step5AcceptanceIntegrationTest` — полный цикл с реальным enqueue и сливом заданий db-scheduler,
  блокировки переходов, override до публикации и сценарии reject (CI с Docker).
- **Тестовый драйвер:** `EngineExternalJobTestDriver` открывает `pollOnce()` для тестов пакета `process`; для волны 2
  тесты движка освобождают чужие блокировки из пакета acquire (как `acquireExternalJob`).

## 5.10 не доставлено

**Flowset Control** (образ админки `stasmakarov/flowset-control-community` в GHCR и сервис в `deploy/compose.yaml`) **не**
в репозитории. Workflow публикации образа не может пушить в реестр с доступным токеном (**403**). Подзадача **5.10** и
родитель **#270** открыты, пока образ не появится или отсрочка не зафиксирована.

## Как проверить

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step5AcceptanceIntegrationTest'
```

- Нужен Docker (Testcontainers и общий образ Flowable); без Docker класс пропускается, а не падает.
- Полный прогон в PR: `./gradlew build` в CI.
- Приёмка 1.7 (`Step17AcceptanceIntegrationTest`) по-прежнему покрывает submit / return / close-meaning без живого
  enqueue; приёмка трека 5 — волны, guards, override, publish и reject.

## Флаги конфигурации

| Свойство | Роль в тестах / эксплуатации |
| --- | --- |
| `EDITORIAL_ENGINE_*` | URL движка, worker id, секрет вебхука, деплой BPMN, опрос |
| `editorial.engine.polling-enabled` | Фоновый reconcile (выкл. в интеграционных тестах движка; явный `reconcileArticle`) |
| `editorial.engine.worker.enabled` | Воркер external jobs (выкл. в `application-test` по умолчанию; вкл. в Step 5) |
| `editorial.engine.worker.poll-interval` | Расписание воркера (в тестах `PT1H`, вручную `pollOnce()`) |
| `db-scheduler.enabled` | Задания check-block (в приёмке вкл.; длинный интервал, ручной drain) |
| `editorial.checks.waves.1` / `.2` | Типы проверок на волну (в приёмке только `typography` на обеих волнах) |
| `editorial.process.wave-timeout` | Таймер волны в движке (в приёмке не укорачивается) |

## Известные ограничения

- Нет ветки **писателя** в BPMN (трек 6).
- Интеграция с движком и приёмка трека 5 — только в CI с **общим контейнером**; локально без Docker тесты
  пропускаются.
- **5.10** (Flowset Control) не сделан — см. выше.
- Приёмка трека 5 **не** использует реле вебхуков 1.7; панель дергается синхронно, reconcile явный (итоговое
  состояние эквивалентно, слабее по таймингу живых вебхуков).
- Точное **число** событий `state.changed` при publish не проверяется.

## Чеклист PR (план реализации §7)

- **Шаг плана:** трек 5, подзадача 5.9 ([#280](https://github.com/digitilius/editorial-lab/issues/280)).
- **Closes:** [#280](https://github.com/digitilius/editorial-lab/issues/280); родитель #270 открыт до 5.10.
- **Контракт / БД / BPMN:** в этом PR не меняются (только тесты и документация).
- **Данные:** синтетические редакции и материалы только в интеграционных тестах.