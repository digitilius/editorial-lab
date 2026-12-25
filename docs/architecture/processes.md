# Перечень процессов

> **2026-11-03, выровнено 2026-12-21 (трек 6.0).** Исполняемый полный цикл MVP — `../process/article-cycle.bpmn` (внешний движок Flowable 8, `digitilius/flowable-engine`, `isExecutable=true`; диаграмма — `../process/article-cycle.png` и `.svg`). **Ядро деплоит `article-cycle.bpmn` (BPMN v3)**; экземпляры, запущенные на деплое v2, дорабатывают своё определение до конца. `first-slice` — исторический артефакт в `docs/process/`, в прод не деплоится. Схемы `../process/v1/*`, `../process/v2/*` — **устаревшие** аналитические (`isExecutable=false`), не исполнять.

## Основные (BPMN)
1. Рассмотрение брифа — подача → рассмотрение → принят / возвращён / отклонён; принятие порождает материал.
2. Жизненный цикл материала — от создания до публикации (самопроверка, проверка, смысл закрыт, выверка, согласование, выпуск).
3. Исправление после выхода — событийный, по сигналу об ошибке в опубликованном.

## Подпроцессы проверок (call activity)
4. Анализ материала (карта, профиль).
5. Проверка фактов.
6. Проверка рисков.
7. Проверка стиля и типографики.
8. Проверка соответствия требованиям.
9. Проверка на ИИ-генерацию.
10. Содержательные находки.

## Вспомогательные
11. Разбор требований (BPMN) — требования свободным текстом → пункты → подтверждение.
12. Согласование (BPMN) — цитаты, спикеры, юрист, в т.ч. через внешний доступ.
13. Обработка находки — не BPMN, логика статусов.

## Административные
14. Приглашение в редакцию (членство) (BPMN).
15. Ведение справочников и памяти редакции — не BPMN, CRUD.

## Концептуальная картина MVP (2026-10-16)
Цикл: создание → черновик (самопроверка) → на проверке → смысл закрыт → готов к выпуску → опубликован; отклонён — с черновика и проверки.

1. Создание материала — импорт docx (Pandoc/docx4j) или вставка.
2. Прогон проверок — подпроцесс, асинхронно; движок на Java, модели через `digitilius-llm-connection` (общий ключ или BYOK); факты и риски через веб-поиск.
3. Самопроверка автора — прогон из «Черновика».
4. Приёмка и разбор смысла — люди, находки.
5. Выверка фактов, стиля, рисков — прогон + решения редактора; держит переход в «Готов к выпуску».
6. Выпуск — экспорт docx/md, «Опубликован» вручную.
7. Передача материала — фиксирует версию, пересчитывает якоря, обновляет «Мои действия».
8. Учёт расхода — по событию прогона: запись расхода, проверка квоты.

Внешние интеграции MVP: модели (коннектор), веб-поиск, ИноМаркер (реестры).

> Устарело частично (вычитка 2026-12-08): после сужения 2026-11-03 веб-поиск, риски через ИноМаркер и «факты через веб-поиск» вне MVP (`../mvp-scope.md`, `../model/states-and-checks.md`, «Состав проверок MVP»).

Решения:
- Очередь прогонов — таблица заданий в PostgreSQL + воркеры в ядре Jmix, без брокера.
- Иноагенты и запрещённые организации — без реестра: найденные в тексте персоны и организации проверяются веб-поиском; в находке ссылка на источник, решает редактор.
  - Уточнено 2026-10-16: основной путь — API ИноМаркера (https://inomarker.ru/documentation/api, REST, `POST /api/v1/check-text`, ключ Bearer; реестры Минюста и ФСБ, ежедневная синхронизация, склонения). Веб-поиск — запасной путь при недоступности или исчерпании лимита. Тариф и условия для сервиса — проверить (https://inomarker.ru/pricing).
- Квоты по умолчанию — лимит в рублях на месяц на редакцию (на общих ключах).
- Открыто: способ веб-поиска (см. `token-accounting.md`).

## Обвязка процесса в ядре (2026-10-16, выровнено 2026-12-07)
Процессы исполняет внешний сервис Flowable 8 (`digitilius/flowable-engine`) — архитектурный выбор. В ядре — тонкий REST-клиент и обработка вебхуков (создание, назначение, завершение задачи). Общая транзакция с движком не нужна: сначала сохраняем данные хоста, потом complete. Шаги агента и человека — обычные user task, взаимозаменяемы переназначением (бриф: `addons/flowable-engine.md`).
1. Проекция задач в «Мои действия» — по вебхуку создания, назначения и завершения user task ядро создаёт или закрывает Действие (материал, членство, тип). Штатный таск-лист движка не показываем.
2. Панель действий — сервис в ядре по текущей задаче собирает кнопки и что держит переход; кнопка вызывает complete на движке с переменной исхода.
3. Назначение исполнителя — **решено Станиславом 2026-12-08:** ядро при старте процесса передаёт переменные (`articleId` = business key, `authorId`, `officeId`, остальные по необходимости); BPMN задаёт исполнителей выражениями над переменными: `assignee="${authorId}"`, `candidateGroups="${officeId}:editor"` (группа «редакция:роль»). Редактор берёт задачу через claim; переназначение — REST движка по команде ядра. В движок не уходят резолверы и бины хоста. `tenantId` = редакция. MVP: автор материала / редактор редакции, несколько редакторов — пул.
4. Проверка прав при завершении — в ядре, по членству и роли в редакции материала; движок людей хоста не знает и права не проверяет.
5. Условия переходов — проверки в ядре («нет открытых обязательных находок») до complete; при запрете задача остаётся.
6. Связка с прогонами — ядро ставит прогон в свою очередь; по завершении шлёт message в движок или закрывает external job. Служебные шаги (проверки, вызовы агента) — external worker с topic (`flowable:type="external-worker"`): ядро забирает их fetch-and-lock, выполняет и завершает; delegateExpression, taskListener и Spring-бинов внутри движка нет (решено 2026-12-08).
7. Передача материала — при обработке вебхука assignment/complete: фиксирует версию, пересчитывает якоря, обновляет исполнителя.
8. Синхронизация состояния — по вебхуку, на входе в этап ядро обновляет состояние материала (фильтры без запросов к движку).
9. Изоляция — в процессе храним только ID материала (business key) и `tenantId`, остальное берём из модели.

## Исполняемый цикл MVP (BPMN v3, 2026-12-21)
Файл `../process/article-cycle.bpmn`, процесс `mvpArticleCycle` (тот же ключ, что у первого среза и v2; **новый хеш BPMN** при деплое v3 даёт новую версию определения в движке). В BPMN **нет** служебных шагов состояния/передачи/guard, `delegateExpression`, слушателей.

**Переменные старта** (ядро при `ArticleService`): `articleId` (business key), `authorId`, `officeId` (`tenantId`), `waveTimeout` (ISO-8601 duration; в проде по умолчанию **PT15M**, в тестах — например **PT3S**); при пути писателя (с **6.7**) — `writerMode` (строка `'true'`) и `writerId` (id членства агента с ролью `author`). До **6.7** ядро может не передавать `writerMode` → шлюз `gwWriter` по умолчанию ведёт в `tDraft`. **`reviewDecision`** ядро передаёт при complete задачи `tReview`: `closeMeaning` | `return` | `reject`.

**Граф (id элементов — контракт для ядра и вебхуков):** старт → `gwWriter` (exclusive gateway по `writerMode`, default `fWriterNo` → `tDraft`) | при `writerMode = 'true'` → `tWriter` (`assignee="${writerId}"`, агент) → `tDraft` (author) → по submit → `stWave1` (`checks.enqueue`, волна по element id) → событийный шлюз `evGw`: message `runsFinished` или таймер `${waveTimeout}` → при таймауте `stExpire1` (`checks.expire`) → `tReview` (редактор) → `gwReview`: смысл закрыт → `stWave2` (`checks.enqueue`, волна 2, **без ожидания в BPMN**) → `tVerify` → `tRelease` → `endPublished`; возврат (default) → снова `tDraft`; отклонение с приёмки — `reviewDecision = reject` на complete `tReview`, не message. **Граничное** interrupting message `rejectRequested` (`bRej`) **только на `tDraft`** (отклонение из черновика); на `tWriter` границы нет. Концы: `endPublished`, `endRejected`.

**Шаг `tWriter` (контракт, реализация ядра — трек 6).** Состояние материала **ASSIGNMENT**, тип действия **`write`** (проекция в ядре — шаг **6.7**). Ядро завершает `tWriter` после версии 1 от агента (**6.14**) или при действии панели **`take-over`** (**6.8**).

**Пока нет активной user task** (ожидание волны 1 между submit и `tReview`) ядро **сохраняет состояние DRAFT** — в BPMN нет задачи «на проверке» на этом участке.

**Состояние материала** ядро **выводит** из активной user task (не пишет service task в движке): `tWriter` → ASSIGNMENT (`write`, проекция с **6.7**); `tDraft` → DRAFT (`self_check`); `tReview` → REVIEW (`review`); `tVerify` → MEANING_CLOSED (`close_meaning`); `tRelease` → READY_TO_RELEASE (`release`); процесс завершён на `endPublished` → PUBLISHED, на `endRejected` → REJECTED. Фиксация версий при передаче и проверки переходов — **в ядре при действии** (`FindingGuard` / `TransitionRules`): при запрете **422** `TRANSITION_BLOCKED`, override с причиной; не в BPMN. Незавершённая волна для guard — только пока на текущей версии есть прогоны волны в `QUEUED`/`RUNNING`; кнопки close-meaning и ready в UI доступны лишь при активных `tReview`/`tVerify`, к которым процесс приходит после успешного `checks.enqueue` соответствующей волны. Блокирующие находки — `../model/states-and-checks.md`.

**Действия `ready` и `publish` (трек 5.7).** На `tVerify` панель даёт кнопку «Готов к выпуску» (`ready`), на `tRelease` — «Опубликовать» (`publish`). Порядок в `ArticleActionService.perform`: членство и открытое `WorkAction` → read-only `getTask` и проверка шага → роль редактора → `FindingGuard` (для `close-meaning` и `ready`; у `publish` guard пустой, но несохранённый черновик даёт **409** `DRAFT_DIRTY` до обращения к движку) → решение о блокировке / override → только затем `claim` и `complete`. Override с непустым списком blockers: обязательная причина, роль редактора, аудит в Event `state.changed` (payload: `override`, `reason`, заголовки blockers, `action`, логический `to`); статусы находок не меняются. При успешном `ready` пишется `ReleaseDecision` (`comment` — причина override или комментарий запроса). При `publish` ядро выставляет `publishedAt`, пишет Event `published`, затем синхронная проекция может дать второй «plain» `state.changed` с `{from,to}` — допустимо. `override=true` при пустых blockers — обычное действие без причины и без override-события.

**Действие `reject` (трек 5.8).** На `tDraft` (DRAFT, `self_check`) и `tReview` (REVIEW, `review`) панель даёт кнопку «Отклонить» (`reject`, обязательная причина, только роль редактора; на черновике кнопка не привязана к assignee). Порядок в `ArticleActionService.perform`: членство и открытое `WorkAction` → read-only `getTask` → для `reject` сначала роль редактора (**403** у автора), затем непустая причина (**400** `VALIDATION`, поле `reason`), затем ветка по шагу. Guards и override не используются. На черновике: корреляция message `rejectRequested` (`tenantId` = office, `businessKey` = articleId), без `claim` задачи; исходы `NO_WAITING_EXECUTION` / `NO_PROCESS_INSTANCE` → **409** `NOT_AVAILABLE`. На приёмке: `claim` при свободной задаче, **без** фиксации handover-версий; `complete` с `reviewDecision=reject`. На `tVerify` / `tRelease` и прочих шагах — **409** `NOT_AVAILABLE`. После успешного шага движка ядро пишет `rejectReason`, `rejectedBy` и Event `rejected` (payload: `reason`, `from`); синхронная проекция по завершённому процессу (`endRejected`) выставляет REJECTED и может дать отдельный `state.changed` — как у `publish`, допустимо.

**External worker topics:** `checks.enqueue` (`stWave1`, `stWave2`), `checks.expire` (`stExpire1`). **Messages:** `runsFinished` (волна 1), `rejectRequested` (только граница на черновике).

**Завершение волны 1 (ядро, трек 5.5):** после успешного `complete` внешней задачи `checks.enqueue` для `stWave1` ядро вызывает `notifyIfFinished` и при готовности всех прогонов волны 1 (включая пустую волну) коррелирует message `runsFinished`. Каждый терминальный прогон волны (`DONE`/`FAILED`/`OUTDATED`) планирует ту же проверку после коммита транзакции финализации. Таймер `waveTimeout` ведёт в `stExpire1` (`checks.expire`): воркер помечает оставшиеся `QUEUED`/`RUNNING` прогоны волны 1 как `FAILED` (процесс идёт в `tReview` без `runsFinished`). Страховка — минутный `ProcessReconciler`: для материала в `DRAFT` без активных user task в движке повторяется `notifyIfFinished(1)` (без лишней корреляции, пока прогоны не завершены).

## Первый срез: тонкий BPMN (2026-12-08)
Файл `../process/first-slice.bpmn` (+ PNG, SVG), ключ `mvpArticleCycle`, версия 1 (номер присваивает Flowable при деплое) — **исторический**, ядро его не деплоит. Исполняемый полный цикл — `../process/article-cycle.bpmn` (та же ключевая пара; версия 2 в проде с **5.3**).
- Старт при создании материала; переменные: `articleId` (он же business key), `authorId`, `officeId` (он же `tenantId`); `reviewDecision` (`closeMeaning` / `return`) ядро передаёт при complete задачи редактора.
- Цепочка: старт «Материал создан» → user task `tDraft` «Черновик и самопроверка» (`assignee="${authorId}"`, состояние DRAFT, `self_check`) → `submit` → user task `tReview` «Приёмка и разбор смысла» (`candidateGroups="${officeId}:editor"`, состояние REVIEW, `review`) → шлюз «Решение редактора?»: `closeMeaning` («принять», `close-meaning`) → конец «Смысл закрыт» (MEANING_CLOSED); иначе `return` («вернуть») → снова `tDraft`.
- Состояния ядро ставит по вебхукам (создана `tDraft` → DRAFT, создана `tReview` → REVIEW, процесс завершён → MEANING_CLOSED). **Агент (D2, 2026-12-21):** системный `User` с `kind=agent` и членством `author` в редакции; шаг писателя в BPMN v3 — `tWriter` с `assignee="${writerId}"` (id этого членства), не `candidateGroups`. `WorkAction.membership` без изменений. Как агент получает задачу и контекст — `security-roles.md`, «Агент получает задачу и контекст».
- В BPMN нет `delegateExpression`, `taskListener`, `class` и выражений с бинами; проверено разбором bpmn-moddle (0 предупреждений) и импортом bpmn-js; импорт в сам Flowable 8 не прогонялся — это приёмка шага 1.7.

### Вебхуки движка 0.2.0 (интеграция)
Образ **0.2.0** шлёт `task.created`, `task.assigned` и `task.completed` на хост; хост отвечает **204** при успехе. Доставка at-least-once, порядок не гарантируется; идемпотентность по `eventId`. Синхронные действия панели (`submit`, `return`, `close-meaning`) обновляют проекцию сразу; вебхуки и минутный опрос сверяют состояние. Нормативный контракт payload и заголовков — в репозитории движка: [webhook-contract.md](https://github.com/digitilius/flowable-engine/blob/main/docs/webhook-contract.md). Локальный compose: движок → `http://app:8090/engine/webhooks`. В CI интеграционные тесты используют реле на `host.testcontainers.internal` (`EngineWebhookRelay` в `Step17AcceptanceIntegrationTest`).

## Решения по циклу MVP (2026-11-03, все рекомендации приняты, внесены в BPMN)
1. Движок не знает людей хоста, штатные группы не привязаны к редакции → **решено (выровнено 2026-12-07):** `tenantId` = редакция, группы кандидатов строкой «редакция:роль», исполнителей резолвит ядро по членству (`assigneeResolver.candidates`); права проверяет приложение. **Уточнено 2026-12-08:** резолвера в BPMN нет; ядро передаёт `authorId` и `officeId` переменными старта, исполнителей задаёт BPMN выражениями (`assignee="${authorId}"`, `candidateGroups="${officeId}:editor"`).
2. Ждать ли волну 1 перед «На проверке» → **решено:** ждать message `runsFinished`, но добавить таймер 15 мин: по нему идти дальше, упавшие прогоны пометить.
3. Волна 2 — автоматически на входе в «Смысл закрыт» или только кнопкой → **решено:** автоматически + повтор кнопкой.
4. Отклонение из «Смысл закрыт» → **решено:** в MVP нет (по `mvp-scope.md` только с черновика и проверки).
5. Возврат из выверки на разбор смысла → **решено:** в MVP нет; при необходимости — комментарий и правка в выверке.
6. Чем помечать путь писателя на старте → **решено:** значение `writer` в enum `ArticleSource`, процесс получает `writerMode` (строка `'true'`). _В BPMN v3 — шлюз `gwWriter`._
7. Исполнитель шага писателя: системный (`agent-writer.md`) или автор → **решено (выровнено 2026-12-07, D2 2026-12-21):** отдельная user task `tWriter`, исполнитель — членство агента (`writerId`, `User.kind=agent`, роль `author`); взаимозаменяемость через переназначение и `take-over`; версия 1 — `authorKind = agent`. _В BPMN v3._
8. Упавшие (failed) прогоны держат «Готов к выпуску» → **решено:** да, до перезапуска или override редактора с причиной.
9. Где хранить override перехода → **решено:** в Event `state.changed` (payload: причина, список находок) и в `ReleaseDecision.comment`; статусы находок не трогать.
10. Старт от брифа → **решено:** позже (брифы вне MVP); точка входа — тот же старт с `source = brief`.

## Трек 9 (bpms.ru, контракт 9.0)

Исполняемые диаграммы MVP — по-прежнему `mvpArticleCycle` ([`article-cycle.bpmn`](../process/article-cycle.bpmn)). Для офиса bpms.ru планируются **дополнительные ключи** (не заменяют MVP по умолчанию):

| Ключ | Файл | businessKey | subjectType |
|------|------|-------------|-------------|
| `digestCycle` | [`bpms-digest.bpmn`](../process/bpms-digest.bpmn) | digestId | DIGEST |
| `translationCycle` | [`bpms-translation.bpmn`](../process/bpms-translation.bpmn) | articleId | ARTICLE |
| `glossaryTermApproval` | [`glossary-term-approval.bpmn`](../process/glossary-term-approval.bpmn) | entryId | GLOSSARY_ENTRY |

External topics: `digest.collect`, `translation.draft`, `checks.enqueue`, `checks.expire`, `translation.revise`, `publish.article`, `glossary.apply`. Старт scheduled-дайджеста — db-scheduler + `OfficeProcess`; параллельные переводы — отдельные экземпляры `translationCycle`, стартуемые ядром после отбора (без call activity в BPMN). Подробно — [`track-9-contracts.md`](track-9-contracts.md).
