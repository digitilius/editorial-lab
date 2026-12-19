# Трек 2: рабочее поле замечаний — статус и приёмка

[English version](track-2-status.md)

Родитель-прототип [#160](https://github.com/digitilius/editorial-lab/issues/160). Интеграция с
реальным API — [#219](https://github.com/digitilius/editorial-lab/issues/219); родительская #219
остаётся открытой, пока её явно не закроют. Подзадача **2.2g**
([#226](https://github.com/digitilius/editorial-lab/issues/226)) добавляет приёмочные тесты фронтенда
и эту страницу (`Closes #226`).

## Статус (2026-12-19)

Подзадачи 2.2a–2.2f смержены; **2.2g**
([#226](https://github.com/digitilius/editorial-lab/issues/226)) добавляет приёмочный тест трека 2 и
двуязычную документацию статуса в текущем PR.

| Шаг | Issue | PR | Название |
| --- | --- | --- | --- |
| 2.2a | [#220](https://github.com/digitilius/editorial-lab/issues/220) | [#227](https://github.com/digitilius/editorial-lab/pull/227) | SSE `run.finished`, ключи запросов и типизированный API-клиент замечаний/проверок |
| 2.2b | [#221](https://github.com/digitilius/editorial-lab/issues/221) | [#228](https://github.com/digitilius/editorial-lab/pull/228) | Реальные замечания, поле, фильтры и режим Работа/Чтение в `ArticlePage` |
| 2.2c | [#222](https://github.com/digitilius/editorial-lab/issues/222) | [#229](https://github.com/digitilius/editorial-lab/pull/229) | Панель запуска и вкладка «Проверки» (полный текст и изменённые блоки) |
| 2.2d | [#223](https://github.com/digitilius/editorial-lab/issues/223) | [#230](https://github.com/digitilius/editorial-lab/pull/230) | UI решений (принять, отклонить, отозвать, запомнить, пакет) |
| 2.2e | [#224](https://github.com/digitilius/editorial-lab/issues/224) | [#231](https://github.com/digitilius/editorial-lab/pull/231) | UI автоправок (одиночные и пакет, подтверждение при перепривязке) |
| 2.2f | [#225](https://github.com/digitilius/editorial-lab/issues/225) | [#232](https://github.com/digitilius/editorial-lab/pull/232) | Ручные замечания и обсуждение |
| 2.2g | [#226](https://github.com/digitilius/editorial-lab/issues/226) | (этот PR) | Приёмочные тесты трека 2 и двуязычная документация статуса |

## Реализованные возможности (трек 2 / реальный API)

- Live events: `run.finished` сбрасывает кэш паспорта и замечаний ([`useLiveEvents.ts`](../frontend/src/events/useLiveEvents.ts)); проверяется в [`useLiveEvents.test.tsx`](../frontend/src/events/useLiveEvents.test.tsx), не в изолированном рендере `ArticlePage` в приёмке.
- Поле замечаний и фильтры (`FindingsFilterBar`, бок о бок на широком viewport).
- Режим Работа / Чтение: карточки и подсветки только в Работе.
- Вкладка «Проверки»: типы волны 1, scope `full` и `changed_blocks`, самопроверка.
- Одиночные и пакетные решения; **запомнить** только у редактора при отклонении.
- Одиночные и пакетные автоправки; подтверждение при якоре `relocated`.
- Ручные замечания и ветвление обсуждения.
- Обновление после фиксации версии (список замечаний и паспорт).

## Что доказывает приёмочный тест

Набор `Track2Acceptance.test.tsx` (настоящий `ArticlePage`, stateful mock HTTP, только синтетика):

1. **`track2FullWorkflow`** — Черновик, переключение Работа/Чтение, полный прогон и изменённые блоки; паспорт отражает постановку в очередь.
2. **`track2AutoFixAndDecisions`** — Автоправки exact/relocated, отклонение с запоминанием редактором, пакетное принятие, пакетные автоправки.
3. **`track2ManualFindingAndDiscussion`** — Ручное замечание уровня документа, список, корень и ответ в обсуждении.
4. **`track2CommitVersionAndReanchor`** — Коммит версии, заметки «Якорь перепривязан» / «Требует перепроверки»; устаревшие при «Показать все статусы».
5. **`track2ReadOnlyMode`** — При `canEdit: false` нет автоправок; создание замечания и обсуждение доступны.

## Как проверить

```bash
cd frontend
npm run check:headers
npm test -- src/findings/Track2Acceptance.test.tsx
npm run lint && npm run typecheck && npm test && npm run build
```

Полный gate — frontend CI на PR. Backend для 2.2g не менялся.

## Вне объёма / отложено

- LLM-блоки проверок (трек 4), полный BPMN-процесс (трек 5).
- Вкладки «Жду других» / «Все мои» в рабочем поле материала.
- Обзор документа / миникарта редактора.

## Чеклист PR (план внедрения §7)

- **Шаг плана:** трек 2, **2.2g** / [#226](https://github.com/digitilius/editorial-lab/issues/226).
- **Closes:** только [#226](https://github.com/digitilius/editorial-lab/issues/226) (не #160, #219).
- **Проверка:** команды выше.
- **Контракт / БД / BPMN:** без изменений.
- **Данные:** только синтетические фикстуры в тестах.