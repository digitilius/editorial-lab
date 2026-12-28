# API для фронтенда (MVP, 2026-10-16)

Своё REST API на Spring MVC в ядре Jmix. Generic REST не подключаем: админка на штатном UI Jmix, а Generic REST — лишний обход логики.
Принципы: операции предметной области, а не CRUD; вся логика и проверка прав по членству — в ядре; фронтенд только показывает и вызывает. Аутентификация — Jmix Authorization Server (OAuth2, токен). Все ответы — DTO, не сущности. Пути — `/api/v1`. **Машиночитаемый контракт — [`api/openapi.yaml`](../../api/openapi.yaml) (2026-11-03), он главнее этой таблицы; описание и расхождения — `contracts/openapi.md`.**

## Я и редакции
| Метод | Путь | Что |
|---|---|---|
| GET | `/me` | профиль, членства (редакция + роль, `workMode`, `demoArticleId`), онбординг (`onboarding`: `state`, `preferredStartFlow`) |
| PATCH | `/me` | имя и фамилия (`firstName`, `lastName`), пароль, редакция по умолчанию (`defaultOffice`; решено Станиславом, 2026-12-12, прежде `currentOffice`). Текущая редакция берётся из пути `/offices/{id}/…`, а не из профиля |
| PATCH | `/me/onboarding` | завершить или пропустить онбординг: `state` (`DONE` \| `SKIPPED`), опционально `preferredStartFlow`, `workMode` (только для редактора редакции по умолчанию) |

## Мои действия и материалы
| Метод | Путь | Что |
|---|---|---|
| GET | `/actions` | «Мои действия» по всем редакциям; фильтры `office`, `state`, `deadline` |
| GET | `/articles` | материалы, доступные мне; фильтры, поиск, архив (`state=published`) |
| POST | `/articles` | создать: `office`, `title`, `source` (`upload` / `paste` / `writer`), `requirementsText`, текст (вставка) или `importId` |
| POST | `/imports` | загрузка docx (multipart) → `importId`, статус, предупреждения |
| GET | `/imports/{id}` | статус импорта |

## Карточка материала
| Метод | Путь | Что |
|---|---|---|
| GET | `/articles/{id}` | шапка: номер (`number`, в пределах редакции), состояние, исполнитель, требования, текущая версия, флаг несохранённых правок |
| GET | `/articles/{id}/panel` | панель действий: текущее действие, что держит переход, доступные кнопки |
| POST | `/articles/{id}/actions/{action}` | выполнить действие панели (`submit`, `close-meaning`, `ready`, `publish`, `reject`, `return`); ядро завершает задачу BPMN и отдаёт новую панель; тело: `reason` (для `reject` и override), `override` (только editor) |
| PATCH | `/articles/{id}` | название, требования, срок |

## Текст и версии
| Метод | Путь | Что |
|---|---|---|
| GET | `/articles/{id}/draft` | рабочий черновик (ProseMirror JSON по `contracts/document-schema.md`; неизвестные узлы при PUT — 422) |
| PUT | `/articles/{id}/draft` | автосохранение; только текущий исполнитель; оптимистическая блокировка по `revision` |
| POST | `/articles/{id}/versions` | зафиксировать версию (комментарий) |
| GET | `/articles/{id}/versions` | список версий |
| GET | `/versions/{id}` | документ версии |
| GET | `/versions/{a}/diff/{b}` | сравнение |
| POST | `/media` | загрузить картинку → `mediaId` для блока |
| POST | `/versions/{id}/exports` | экспорт `docx` / `md` → файл |

Сводка версии (`TextVersionSummary`) для `reason = handover` содержит `handoverFrom` и `handoverTo`
(`MemberRef`): кто и кому передал материал. Для остальных версий оба поля равны `null`.

## Писатель (2026-11-03)
| Метод | Путь | Что |
|---|---|---|
| GET/POST | `/articles/{id}/sources` | документы-источники: url, файл, заметка, расшифровка |
| DELETE | `/sources/{id}` | убрать источник |
| GET/PUT | `/articles/{id}/outline` | план (меняется и через чат) |
| GET/POST | `/articles/{id}/chat` | сообщения; ответ агента — асинхронно: поток фрагментов SSE `chat.delta`, затем итоговое `chat.message` (`contracts/llm-gateway.md`) |
| POST | `/articles/{id}/chat/cancel` | отменить текущий ответ агента; частичный текст сохраняется с `interrupted=true` |
| POST | `/chat/{id}/proposal/{decision}` | принять / отклонить предложенную правку (`accept` / `reject`) |
| POST | `/articles/{id}/writer/draft` | написать черновик по плану и источникам → версия 1 от агента |
Промпты — только в админке (Jmix UI), в API их нет; агент берёт утверждённые версии.

## Проверки и паспорт
| Метод | Путь | Что |
|---|---|---|
| POST | `/articles/{id}/runs` | запустить проверки: `types`, `scope`; если есть несохранённые правки — 409 с предложением зафиксировать версию |
| GET | `/articles/{id}/runs` | паспорт: прогоны, версия, статус, устаревшие |
| GET | `/runs/{id}` | статус и отчёт прогона |

## Находки
| Метод | Путь | Что |
|---|---|---|
| GET | `/articles/{id}/findings` | находки с якорями для заданной версии (`anchors: []` — на весь документ; формат — `contracts/anchor.md`); фильтры тип, важность, статус |
| POST | `/articles/{id}/findings` | ручная находка или комментарий (якорь) |
| POST | `/findings/{id}/decision` | `accept` / `reject` / `withdraw`, комментарий, `remember` (только редактор) |
| POST | `/findings/decisions` | пакетное решение (принять автоправки) |
| GET/POST | `/findings/{id}/discussion` | обсуждение |

## Справочники и настройки (редактор)
| Метод | Путь | Что |
|---|---|---|
| GET/PUT | `/offices/{id}/settings` | типографика, включённые проверки |
| PATCH | `/offices/{id}/work-mode` | режим работы редакции (`SOLO` \| `TEAM`), только editor |
| GET/POST, PATCH/DELETE | `/offices/{id}/dictionaries`, `/offices/{id}/dictionaries/{d}` | справочники: стайлгайд, глоссарий, стоп-слова |
| GET/POST, PATCH/DELETE | `/offices/{id}/dictionaries/{d}/entries`, `…/entries/{e}` | записи справочника |
| GET | `/offices/{id}/memory` | «больше не показывать»: список |
| DELETE | `/offices/{id}/memory/{m}` | вернуть (снять запрет) |
| GET/PUT | `/offices/{id}/model-connection` | BYOK; ключ только на запись |
| GET | `/offices/{id}/usage` | расход токенов за месяц по целям; квота — `null` (деньги позже) |

## Дайджест (трек 9.6)

- `GET /offices/{id}/digests` — список дайджестов редакции (`DigestSummary`, поле `status`).
- `POST /offices/{id}/digests` — ручной запуск дайджеста (редактор); тело `{ "processKey"?: string }`.
- `GET /offices/{id}/digests/{digestId}` — дайджест с пунктами (`Digest`, `DigestItem.createdArticleId`).
- `PATCH /offices/{id}/digests/{digestId}/items` — отметки кандидатов (`selected`, `translationMode`, `assistantNote`), только при `status=SELECTION`.
- `POST /digests/{digestId}/actions/complete-selection` — завершение отбора, ответ `DigestActionPanel`.

## Лог событий
| Метод | Путь | Что |
|---|---|---|
| GET | `/articles/{id}/events` | история материала |
| GET | `/offices/{id}/events` | лента редакции: фильтры период, тип, кто, материал; автор видит события своих материалов и общие события редакции |

## События (поток)
- Статусы прогонов и обновление «Моих действий» — Server-Sent Events: `GET /events` (поток для текущего пользователя: `run.finished`, `action.created`, `article.changed`, `chat.delta`, `chat.message`). Polling — запасной вариант. Авторизация — заголовок `Authorization` (fetch-стрим, не `EventSource`), повтор по `Last-Event-ID` (5 мин), heartbeat 25 с.

## Ошибки
- Формат — `application/problem+json` (RFC 9457) с полем `code` (`api/openapi.yaml`, `ErrorCode`).
- 403 — нет членства или роли в редакции материала; 409 — конфликт (несохранённые правки, черновик правит не исполнитель, устаревший `revision`); 422 — переход не разрешён (`blockers`), неизвестный узел документа, несовместимая `schemaVersion`, нет утверждённого промпта, отказ ключа BYOK; 429 — квота или лимит частоты.
