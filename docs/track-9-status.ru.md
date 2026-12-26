# Трек 9: pipeline bpms.ru — статус и приёмка

[English version](track-9-status.md)

Родительская задача [#402](https://github.com/digitilius/editorial-lab/issues/402): дайджест, перевод, глоссарий и публикация в ядре editorial-lab для bpms.ru.

## Статус (2026-12-26)

| Шаг | Задача | PR | Кратко |
| --- | --- | --- | --- |
| 9.0 | [#403](https://github.com/digitilius/editorial-lab/issues/403) | [#419](https://github.com/digitilius/editorial-lab/pull/419) | Контракты и решения (D1–D6) |
| 9.1 | [#404](https://github.com/digitilius/editorial-lab/issues/404) | [#420](https://github.com/digitilius/editorial-lab/pull/420) | Процессы редакции (`OfficeProcess`) и целевой деплой из админки |
| 9.2 | [#405](https://github.com/digitilius/editorial-lab/issues/405) | [#421](https://github.com/digitilius/editorial-lab/pull/421) | Полиморфная проекция задач и `WorkAction` |
| 9.3 | [#406](https://github.com/digitilius/editorial-lab/issues/406) | [#422](https://github.com/digitilius/editorial-lab/pull/422) | Сущности `OfficeFeedSource`, `Digest`, `DigestItem` и экраны админки |
| 9.4 | [#407](https://github.com/digitilius/editorial-lab/issues/407) | [#423](https://github.com/digitilius/editorial-lab/pull/423) | Сборщик дайджеста: RSS/Atom/HTML, LLM-сводки, `digest.collect` |
| 9.5 | [#408](https://github.com/digitilius/editorial-lab/issues/408) | [#424](https://github.com/digitilius/editorial-lab/pull/424) | Запуск процессов по расписанию (db-scheduler, cron/TZ, защита от дублей) |
| 9.6 | [#409](https://github.com/digitilius/editorial-lab/issues/409) | [#425](https://github.com/digitilius/editorial-lab/pull/425) | API дайджеста и отбора кандидатов, запуск процесса перевода |
| 9.7 | [#410](https://github.com/digitilius/editorial-lab/issues/410) | [#426](https://github.com/digitilius/editorial-lab/pull/426) | Экран еженедельного дайджеста и обновления «Моих действий» |
| 9.8 | [#411](https://github.com/digitilius/editorial-lab/issues/411) | [#427](https://github.com/digitilius/editorial-lab/pull/427) | Режим перевода Писателя |
| 9.9 | [#412](https://github.com/digitilius/editorial-lab/issues/412) | [#428](https://github.com/digitilius/editorial-lab/pull/428) | Исполнение BPMN перевода bpms.ru и волны проверок на процесс |
| 9.10 | [#413](https://github.com/digitilius/editorial-lab/issues/413) | [#429](https://github.com/digitilius/editorial-lab/pull/429) | Трёхколоночная вычитка перевода |
| 9.11 | [#414](https://github.com/digitilius/editorial-lab/issues/414) | [#430](https://github.com/digitilius/editorial-lab/pull/430) | Решения по терминам глоссария (backend) |
| 9.12 | [#415](https://github.com/digitilius/editorial-lab/issues/415) | [#431](https://github.com/digitilius/editorial-lab/pull/431) | Карточка решения по термину, журнал и задача согласования |
| 9.13 | [#416](https://github.com/digitilius/editorial-lab/issues/416) | [#432](https://github.com/digitilius/editorial-lab/pull/432) | Метаданные публикации, чек-лист стандартов и предпросмотр шлюза выпуска |
| 9.14 | [#417](https://github.com/digitilius/editorial-lab/issues/417) | [#433](https://github.com/digitilius/editorial-lab/pull/433) | SPI `PublicationAdapter`, воркер `publish.article` и REST-адаптер WordPress |
| 9.15 | [#418](https://github.com/digitilius/editorial-lab/issues/418) | этот PR | E2E и настройка редакции bpms.ru |

## Решения

См. D1–D6 в [`architecture/track-9-contracts.md`](architecture/track-9-contracts.md) и [журнал решений](README.md#решения).

## Что сделано (9.15)

- Сид исполнения `backend/src/main/resources/processes/digestCycle.bpmn` и deployed v1 в хранилище.
- `Step9BpmsRuAcceptanceIntegrationTest` — расписание дайджеста, отбор, параллельные переводы, шлюз выпуска, публикация, BPMN глоссария (Docker).
- `deploy/bpms-ru-office-setup.sql` — идемпотентная настройка редакции `bpms-ru`.
- Руководство: [`bpms-ru-office-setup.ru.md`](bpms-ru-office-setup.ru.md).

## Приёмка

Трек 9 принят после слияния **9.15**: зелёный CI, E2E покрывает pipeline, задокументирована настройка редакции.

## Настройка редакции bpms.ru

См. [`bpms-ru-office-setup.ru.md`](bpms-ru-office-setup.ru.md).

## Как проверить

```bash
cd backend
./gradlew test --tests 'com.digitilius.editoriallab.process.Step9BpmsRuAcceptanceIntegrationTest'
./gradlew test --tests 'com.digitilius.editoriallab.process.ProcessDeployerTest'
./gradlew test --tests 'com.digitilius.editoriallab.process.ArticleCycleProcessStorageSeederIntegrationTest'
./gradlew test --tests 'com.digitilius.editoriallab.security.IsolationRoleTest'
```

E2E требует Docker. Без Docker класс приёмки пропускается.

## Ограничения

- Полный файл **BPM glossary v0.2** в репозитории отсутствует; импорт через админку после получения от редакции.
- Учётные данные WordPress — только в админке, не в SQL и не в git.
- Обновление WordPress до **6.x** на bpms.ru может требовать ручной публикации до готовности сайта.
- E2E движка — в CI с Docker.