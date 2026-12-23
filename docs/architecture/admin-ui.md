# Админские экраны (Jmix Flow UI, MVP, 2026-10-16)

Штатный Jmix Flow UI (Vaadin), только для роли `admin` (Станислав). Список + деталь на сущность, генерация Studio, минимум доработок. Рабочий интерфейс редакций — отдельный фронтенд (`frontend.md`).

## Редакции и люди
1. **Редакции** — список (название, статус, число членств, расход за месяц), деталь: название, slug, статус, лимит ₽/мес; вкладки «Членства», «Настройки», «Расход». Действие «Приостановить». Лимит и вкладка «Расход» реализованы; **принудительная блокировка по квоте ₽ отложена** (до появления enforcement): пока учёт и отображение, без автоматической остановки вызовов LLM.
2. **Пользователи** — штатный экран Jmix, доработать: членства во вкладке, «Сбросить пароль», активен/нет. Назначение Jmix-ролей — штатное.
3. **Членства** — список с фильтром по редакции и пользователю; деталь: пользователь, редакция, роль, активно. Быстрое действие «Создать пользователя и членство» — один диалог для приглашённого редактора. Диалог сразу выдаёт Jmix-роли: `member`, `isolation` и `ui-minimal` (как у демо-пользователей), плюс `editor`, если роль членства — редактор.

## Модели и деньги
4. **Подключения к моделям** — общие (без редакции) и BYOK редакций; провайдер, модель, вид, base URL, умеет искать, активно. Ключ — только на запись, показывается маской. Действие «Проверить подключение» реализовано.
5. **Расход** — записи расхода, фильтры редакция / период / вид / свой ключ; итоги по редакции за месяц.
6. **Квоты** — по редакции и месяцу: лимит, потрачено, заблокировано; действие «Снять блокировку». До enforcement — **только просмотр и ручная разблокировка**, без автоматической блокировки по превышению лимита.

## Промпты агента
12. **Промпты** — промпты агента-писателя и чата (план, черновик, правка фрагмента, исправление находок, снятие ИИ-штампов): общие и, при необходимости, для конкретной редакции; модель для письма; версия промпта и дата. Только `admin`.
    2026-11-03: промпты проверок тоже здесь. Версии со статусами черновик → на ревью → утверждена → выведена (`PromptVersion`, `../model/entities.md`); действия «Отправить на ревью», «Утвердить» / «Отклонить» (ревьюер, комментарий обязателен; отклонённая версия сразу «выведена», правка — новая версия), «Вывести». В работу идёт только утверждённая версия; сравнение версий и просмотр, где версия использовалась (прогоны, сообщения чата), реализованы.

## Справочники по умолчанию
7. **Стартовые справочники** — стайлгайд и глоссарий ИТ, типографика по умолчанию; копируются в новую редакцию при создании. **Отложено** (трек 7 D3): отдельный экран платформенных стартовых справочников не входит в 7.0–7.17.

## Эксплуатация
8. **Прогоны и очередь** — прогоны и задания очереди: статус, ошибки, попытки. Реализовано действие **«Перезапустить»** для сбойных прогонов и подходящих (незанятых) строк очереди. В дизайне также **«Снять блокировку»** для задания с устаревшим `picked`; **отложено** — в 7.14 только перезапуск, без сброса блокировки занятого задания (см. [`track-7-status.md`](../track-7-status.md)).
9. **Материалы (просмотр)** — только чтение для поддержки: состояние, исполнитель, версии, прогоны.
10. **Процессы BPMN** — _устарело (2026-12-08):_ в Jmix-админке экранов нет: процессы исполняет внешний движок Flowable (аддон Jmix BPM не подключаем). Экземпляры, задачи и инциденты — через закрытый REST движка, позже Flowset Control (`../backlog.md`; не в первом срезе). _Исправлено при вычитке 2026-12-08: раньше здесь были «штатные экраны аддона BPMN»._

    **Актуально (трек 7, D1):** админ платформы в Jmix — встроенный BPMN-редактор (`@digitilius/flowable-bpmn-editor`), список версий процесса, «Проверить» (серверная валидация), деплой версии, прошедшей валидацию, **во все редакции**. XML хранится в БД (`ProcessDefinition` / `ProcessVersion`, см. `../model/entities.md`); файл `backend/src/main/resources/processes/article-cycle.bpmn` — только **начальный сид** (версия 1 при пустой БД). **Flowset Control** ([`../../deploy/README.ru.md`](../../deploy/README.ru.md) § Flowset Control) — операции над движком (экземпляры, инциденты), не авторинг BPMN. Исполняемый контракт и идентификаторы — `processes.md`, `ArticleCycleProcess.java`; структурный эталон — `ArticleCycleBpmnStructureTest` в backend.

11. **Аудит** — штатные Entity Log и сессии. **Отложено** (трек 7 D3): отдельная настройка аддона Entity Log для редакционного аудита не входит в 7.0–7.17; в MVP — штатное Jmix по необходимости.

## Штатное Jmix, без доработок
Ресурсные и row-level роли, Entity Inspector (только `admin`), настройки приложения.

## Трек 7: админка и BPMN-редактор

Трек **завершён** (подзадачи 7.0–7.17 влиты). Родитель [#357](https://github.com/digitilius/editorial-lab/issues/357). Таблица PR, приёмка и ограничения — [`track-7-status.md`](../track-7-status.md) / [`.ru.md`](../track-7-status.ru.md). Ниже — фокус шагов и нормативные схемы (D1–D3, шаг 7.0 [#358](https://github.com/digitilius/editorial-lab/issues/358)).

| Шаг | Подзадача | Фокус |
|-----|-----------|--------|
| 7.0 | [#358](https://github.com/digitilius/editorial-lab/issues/358) | Контракты и решения (D1–D3) |
| 7.1 | [#359](https://github.com/digitilius/editorial-lab/issues/359) | Пакет и интеграция `@digitilius/flowable-bpmn-editor` 0.1.0 (vendored npm tarball) |
| 7.2 | [#360](https://github.com/digitilius/editorial-lab/issues/360) | Vaadin Flow wrapper для FlowableBpmnEditor и admin-only экран «Процессы» |
| 7.3 | [#361](https://github.com/digitilius/editorial-lab/issues/361) | Панель инструментов BPMN-редактора |
| 7.4 | [#362](https://github.com/digitilius/editorial-lab/issues/362) | Сущности хранения BPMN (`ProcessDefinition` / `ProcessVersion`) и сид v1 |
| 7.5 | [#363](https://github.com/digitilius/editorial-lab/issues/363) | Оргмодель, часть 1: namespace moddle и группа «Исполнитель» |
| 7.6 | [#364](https://github.com/digitilius/editorial-lab/issues/364) | Оргмодель, часть 2: data providers, cleanup, подписи RU |
| 7.7 | [#365](https://github.com/digitilius/editorial-lab/issues/365) | Серверная валидация BPMN |
| 7.8 | [#366](https://github.com/digitilius/editorial-lab/issues/366) | UI списка процессов и истории версий |
| 7.9 | [#367](https://github.com/digitilius/editorial-lab/issues/367) | Деплой из админки и защита `ProcessDeployer` |
| 7.10 | [#368](https://github.com/digitilius/editorial-lab/issues/368) | Экран расхода |
| 7.11 | [#369](https://github.com/digitilius/editorial-lab/issues/369) | Карточка редакции: лимит и вкладка расхода |
| 7.12 | [#370](https://github.com/digitilius/editorial-lab/issues/370) | «Проверить подключение» на подключениях LLM |
| 7.13 | [#371](https://github.com/digitilius/editorial-lab/issues/371) | Diff версий промпта и просмотр использования |
| 7.14 | [#372](https://github.com/digitilius/editorial-lab/issues/372) | Прогоны и очередь с перезапуском |
| 7.15 | [#373](https://github.com/digitilius/editorial-lab/issues/373) | Экран материалов (только чтение) |
| 7.16 | [#374](https://github.com/digitilius/editorial-lab/issues/374) | Приёмка трека 7 (`Step7AcceptanceIntegrationTest`) |
| 7.17 | [#375](https://github.com/digitilius/editorial-lab/issues/375) | Документация и статус трека 7 |

**Отложено за пределами 7.0–7.17:** enforcement квоты ₽; аудит через Entity Log (п. 11 выше); стартовые справочники платформы (п. 7); отдельное BPMN и ACL редактора **по редакции** (D1).

### Хранение BPMN (реализовано 7.4–7.9)

Схема сущностей и enum — [`../model/entities.md`](../model/entities.md) §«Процессы BPMN (админка, Трек 7)». Кратко:

- Одна строка `ProcessDefinition` для MVP (`key = mvpArticleCycle`); каждое сохранение XML — новая строка `ProcessVersion` (XML после сохранения неизменяем).
- Имя деплоя в движке детерминировано: `article-cycle-` + первые 12 hex SHA-256 от `bpmnXml` (как `ProcessDeployer` / `ArticleCycleProcess.DEPLOYMENT_PREFIX`); **отдельное JSON-поле с deploymentId по офисам не храним**.
- Деплой из админки: для каждой `EditorialOffice` — существующий API деплоя с XML выбранной версии; обновляются `ProcessDefinition.deployedVersion`, `ProcessVersion.deployedAt` / `deployedBy`, статус версии `deployed`. Деплоить можно только версию в статусе `validated` или уже `deployed` (повторный деплой той же версии).
- **`ProcessDeployer`:** `resolveTarget()` при старте: если задан `ProcessDefinition.deployedVersion`, `ensureDeployed` использует `bpmnXml` / `sha256` этой версии и имя `article-cycle-<hash>`; classpath — только когда нет определения или развёрнутой версии. Админский деплой **не** перезаписывается устаревшим classpath при перезапуске (шаг 6 в `Step7AcceptanceIntegrationTest`).
- Канонический XML после деплоя из админки — в БД; `docs/process/article-cycle.bpmn` и classpath — эталон для разработки; рекомендация: обновлять docs/classpath в том же PR, что и деплой новой платформенной версии.

### Namespace moddle `editlab` (D2; реализовано в редакторе)

| Параметр | Значение |
|----------|----------|
| Prefix | `editlab` |
| URI | `https://digitilius.ru/editorial-lab/bpmn` (стабильный, не привязан к GitHub Pages) |
| Тип | `EditlabAssignment` extends `bpmn:UserTask` (дескриптор в стиле sample extension редактора) |
| Атрибут `executor` | `author` \| `writer` \| `officeEditors` |
| Атрибут `pool` | string, опц.; зарезервирован под именованные пулы позже; **неизвестные значения `executor` / `pool` сохраняются** при round-trip |
| Расширение | Новые коды `executor` / `pool` можно добавлять без смены prefix/URI |

**Поведение редактора:** группа свойств «Исполнитель» записывает атрибуты `editlab:executor` (и при необходимости `editlab:pool`) на самом `userTask` и атрибуты Flowable:

| `executor` | Flowable |
|------------|----------|
| `author` | `flowable:assignee="${authorId}"` |
| `writer` | `flowable:assignee="${writerId}"` |
| `officeEditors` | `flowable:candidateGroups="${officeId}:editor"` |

**Runtime:** движок использует только `flowable:assignee` и `flowable:candidateGroups` (`processes.md`); namespace `editlab:*` — метаданные редактора, Flowable 8 неизвестные namespace игнорирует. Новых сущностей пулов нет; `assigneeResolver` в BPMN по-прежнему запрещён.

Для валидатора MVP user tasks — только идентификаторы из `ArticleCycleProcess` / `ArticleCycleBpmnStructureTest.FLOW_NODES`: `tWriter`, `tDraft`, `tReview`, `tVerify`, `tRelease` (остальные узлы — не user task).

### Серверная валидация BPMN (реализовано; норматив)

Кнопка «Проверить» и преддеплойная проверка. Результат — JSON в `ProcessVersion.validationResult`: `{ "errors": [], "warnings": [] }`; списки показываются в UI. **Ошибки блокируют деплой; предупреждения — нет.** Эталон структуры — `ArticleCycleBpmnStructureTest` и `backend/src/main/resources/processes/article-cycle.bpmn`; константы топиков и сообщений — `ArticleCycleProcess.java`.

| Правило | Содержание | Уровень |
|---------|------------|---------|
| V1 | Корректный XML; модель BPMN 2.0 разбирается | Error |
| V2 | Ровно один исполняемый `process` с `@id="mvpArticleCycle"`; других исполняемых процессов нет | Error |
| V3 | Все id из контракта (`FLOW_NODES` в тесте) присутствуют **ровно один раз** с ожидаемым типом элемента | Error |
| V4 | External-worker: только `stWave1`, `stWave2` (topic `checks.enqueue`), `stExpire1` (topic `checks.expire`); `flowable:type="external-worker"`; нет других service task с `external-worker` и неизвестным topic | Error |
| V5 | Назначения user task: только `flowable:assignee` ∈ `{${authorId}, ${writerId}}` или `flowable:candidateGroups` = `${officeId}:editor`; без `candidateUsers` и иных выражений; контракт: `tWriter` → `${writerId}`, `tDraft` → `${authorId}`, `tReview` / `tVerify` / `tRelease` → `${officeId}:editor` | Error |
| V6 | Запрещённые конструкции в модели (без текста `<documentation>`): `delegateExpression`, `flowable:class`, `taskListener`, `flowable:expression`, `assigneeResolver`, `transitionAllowed`, `articleStateDelegate`, `transitionGuardDelegate` (как в структурном тесте; `conditionExpression` и `${...}` в условиях и таймерах разрешены) | Error |
| V7 | Сообщения: `runsFinished` на `catchRuns1`; `rejectRequested` на граничном `bRej`, прикреплённом только к `tDraft` | Error |
| V8 | `gwWriter`: default `fWriterNo`; на ветке писателя условие с `writerMode == 'true'` | Error |
| V9 | Таймер `timer1`: выражение длительности использует `${waveTimeout}` | Error |

**Предупреждения:** отсутствие BPMN DI shape для id контракта; `editlab:executor` не согласован с атрибутами Flowable на том же user task; неизвестные значения `editlab:*`; опционально — сбой парсера Flowable BPMN XML converter, если подключён только как совет (7.7).

После успешной проверки без ошибок версия переводится в `validated` (`ProcessVersionStatus`), фиксируется `validatedAt`.
