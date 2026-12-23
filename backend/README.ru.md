# Бэкенд Editorial Lab

[English version](README.md)

Бэкенд Editorial Lab на Jmix 3 (Jmix 3.1.1, Spring Boot 4.1, Java 21, Gradle 9.8, базовый пакет `com.digitilius.editoriallab`).
Каркас шага 1.1: админка Jmix, аддон Authorization Server (только клиент-заглушка), русский перевод, PostgreSQL через Liquibase и Spring Boot Actuator.

Зависимости из GitHub Packages: `com.digitilius:jmix-sse-starter` и `online.digitilius:llm-connection-starter:0.2.1` (те же `gpr.user`/`gpr.key`, что в корневом [README](../README.ru.md)).

## Сборка и тесты

```bash
./gradlew build          # компиляция, spotlessCheck (заголовки лицензии), тесты
./gradlew spotlessApply  # проставить недостающие заголовки лицензии
```

Тесты идут на HSQLDB в памяти, сервер БД не нужен.
Тесты импорта и экспорта запускают настоящий [Pandoc](https://pandoc.org/): установите Pandoc 3.14 (эта версия закреплена в `deploy/Dockerfile` и CI), например `brew install pandoc` на macOS. Если его нет в `PATH`, задайте `EDITORIAL_PANDOC_EXECUTABLE`.

## Локальный запуск

Чтобы поднять весь стенд (приложение, движок и обе базы), используйте docker compose: см. [deploy/README.ru.md](../deploy/README.ru.md).

Поднимите PostgreSQL 16, затем:

```bash
EDITORIAL_DB_URL=jdbc:postgresql://localhost:5438/editlab \
EDITORIAL_DB_USER=editlab EDITORIAL_DB_PASSWORD=editlab \
./gradlew bootRun
```

Указанные значения — значения по умолчанию. Приложение слушает порт 8090 (`SERVER_PORT`).
Откройте <http://localhost:8090> и войдите как `admin` / `admin` (пользователь только для разработки: смените пароль до любого реального развёртывания).
`GET /actuator/health` отдаёт `{"status":"UP"}` без аутентификации.

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `EDITORIAL_DB_URL` | `jdbc:postgresql://localhost:5438/editlab` | JDBC URL |
| `EDITORIAL_DB_USER` | `editlab` | Пользователь БД |
| `EDITORIAL_DB_PASSWORD` | `editlab` | Пароль БД (значение для разработки) |
| `SERVER_PORT` | `8090` | HTTP-порт |
| `EDITORIAL_SESSION_TIMEOUT` | `12h` | Максимальное время неактивности HTTP-сессии сервера авторизации (`JSESSIONID`). После перезагрузки SPA вход без пароля через `/oauth2/authorize` зависит от этого; OAuth-токены в памяти настраиваются отдельно (`EDITORIAL_SPA_*_TOKEN_TTL` в `application.properties`). |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | Секрет клиента-заглушки OAuth без ролей |
| `EDITORIAL_FILES_SIGNING_SECRET` | пусто (случайный ключ при старте) | HMAC-ключ подписанных ссылок на файлы (`/files/**`), не короче 32 символов; **обязателен** при `SPRING_PROFILES_ACTIVE=prod`, иначе задайте вне локальной разработки или ссылки ломаются при перезапуске |
| `EDITORIAL_FILES_PUBLIC_BASE_URL` | пусто (адрес из запроса) | Абсолютный базовый адрес ядра в подписанных ссылках, например за обратным прокси |
| `EDITORIAL_ENGINE_ENABLED` | `true` | Обращается ли ядро к flowable-engine; `false` — работа без процессов |
| `EDITORIAL_ENGINE_URL` | `http://localhost:8086` | Базовый URL flowable-engine |
| `EDITORIAL_ENGINE_USER` / `EDITORIAL_ENGINE_PASSWORD` | `app` / пусто | REST-учётка приложения в движке (`ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` движка) |
| `EDITORIAL_ENGINE_WEBHOOK_SECRET` | пусто (вебхуки отвергаются) | Общий с движком секрет подписи вебхуков (HMAC-SHA256) |
| `EDITORIAL_ENGINE_POLLING_ENABLED` | `true` | Сверка с движком при старте и раз в минуту |

## LLM-шлюз

Подробности и команда проверки: [статус трека 4](../docs/track-4-status.ru.md). Свойства шлюза в `application.properties`:

| Свойство | По умолчанию | Назначение |
| --- | --- | --- |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` (`digitilius.llm.encryption-password`) | dev-значение | Шифрует хранимые API-ключи; при `SPRING_PROFILES_ACTIVE=prod` не короче 32 символов |
| `editorial.llm.retry.backoffs` / `editorial.llm.retry.max-retry-after` | `2s,8s` / `30s` | Паузы повторов шлюза и верхняя граница `Retry-After` |
| `editorial.llm.stream.timeout` | `10m` | Общий дедлайн одного потока |
| `editorial.llm.byok-failed-event.dedupe-window` | `10m` | Одно событие `byok.key.failed` на подключение за окно |
| `EDITORIAL_LLM_TRACE_RETENTION` / `EDITORIAL_LLM_TRACE_CLEANUP_INTERVAL` | `14d` / `6h` | Срок хранения и период очистки `LlmTrace` (журнал выключен, пока админ платформы не включит его для редакции) |

## Движок процессов

Цикл материала исполняется BPMN-процессом во [flowable-engine](https://github.com/digitilius/flowable-engine) (шаг 1.7). Ядро обращается к нему по REST с Basic-аутентификацией и короткими таймаутами:

- Файл classpath `src/main/resources/processes/article-cycle.bpmn` (копия `docs/process/article-cycle.bpmn`; их равенство проверяет тест) — **начальный сид** (версия 1 в БД при пустой таблице). При старте `ProcessDeployer` деплоит BPMN из `ProcessDefinition.deployedVersion` (версия, развёрнутая из Jmix-админки), и только при отсутствии развёрнутой версии — fallback на classpath; админский деплой **не откатывается** перезапуском. Деплой — в каждую редакцию; id редакции — тенант движка. В имени деплоймента хеш BPMN (`article-cycle-<hash>`), поэтому тот же контент не деплоится повторно. Редакция, созданная позже, деплоится при первом старте процесса.
- Создание материала запускает процесс `mvpArticleCycle` после коммита транзакции: business key — id материала, переменные `articleId`, `authorId` (id членства автора) и `officeId`. Если движок недоступен, материал всё равно создаётся, без процесса; процесс запускается позже.
- События задач движка приходят на `POST /engine/webhooks` (вне `/api/v1`, без аутентификации пользователя). Запрос принимается только с `X-Webhook-Signature: sha256=<hex>` — HMAC-SHA256 от сырого тела с секретом `EDITORIAL_ENGINE_WEBHOOK_SECRET` (сравнение за постоянное время); иначе 401. Каждый `eventId` обрабатывается один раз. Тело говорит только, какой процесс смотреть: ядро читает текущие задачи по REST и обновляет рабочие действия (`WorkAction`), состояние материала (DRAFT, REVIEW, MEANING_CLOSED) и текущего исполнителя, затем публикует `action.created` / `article.changed` в SSE. Если движок недоступен, ответ 503, и движок повторяет доставку.
- `GET /articles/{id}/panel` и `POST /articles/{id}/actions/{action}`: автор сдаёт черновик (`submit`; если черновик менялся, он сначала фиксируется версией), редактор принимает (`close-meaning`) или возвращает (`return`). Редактор берёт приёмку из пула неявно первым действием; если её уже держит другой редактор — 409. После завершения задачи в движке ядро сразу обновляет состояние, рабочие действия и панель. Действие не по текущему шагу — 409; движок недоступен — 503.
- `GET /actions` — открытые рабочие действия текущего пользователя по всем редакциям: назначенные на его членства и приёмки в пуле редакций, где он редактор (фильтры `office`, `state`, `deadlineBefore`).
- Опрос при старте и раз в минуту запускает процесс для материалов в DRAFT без процесса (созданных до шага 1.7 или пока движок лежал) и сверяет материалы, у которых открытые рабочие действия расходятся с активными задачами движка, — так добираются потерянные вебхуки.

Интеграционные тесты движка (`process/*IntegrationTest`) поднимают опубликованный образ `ghcr.io/digitilius/flowable-engine:0.2.0` через Testcontainers на случайных портах; без Docker они пропускаются. Приёмка 1.7.5 (`Step17AcceptanceIntegrationTest`) проксирует живые вебхуки движка через реле на хосте в приложение и выполняется только в CI с Docker. Compose задаёт `EDITORIAL_ENGINE_WEBHOOK_SECRET` приложению и то же значение как `ENGINE_WEBHOOK_SECRET` движку.

## Импорт и экспорт

Ядро конвертирует документы через [Pandoc](https://pandoc.org/) (версия — в разделе «Сборка и тесты»). Операции:

- `POST /imports` синхронно конвертирует docx; затем `POST /articles` с `source: upload` и `importId` создаёт материал. Картинки (png, jpeg, gif, webp, до 10 МБ) сохраняются как медиа материала.
- `POST /articles` с `textFormat: markdown` разбирает вставленный markdown; без поля текст остаётся плоским.
- `POST /versions/{id}/exports` собирает docx или markdown (zip с `media/`, если в тексте есть картинки) и отдаёт подписанную ссылку на скачивание.
- Картинки и файлы экспорта отдаются на `/files/**` по подписанным HMAC ссылкам без Bearer (по умолчанию 15 минут); вне локальной разработки задайте `EDITORIAL_FILES_SIGNING_SECRET`. При пустом `EDITORIAL_FILES_PUBLIC_BASE_URL` ссылки строятся от хоста текущего запроса (same-origin через nginx или Vite). За TLS-прокси он должен передавать `X-Forwarded-Proto: https` (`server.forward-headers-strategy=native`); cookie сессии — `HttpOnly` и `SameSite=Lax`, с `Secure` при HTTPS-запросе. Лимит неактивности servlet-сессии сервера авторизации по умолчанию **12h** (`EDITORIAL_SESSION_TIMEOUT`), а не скрытые 30 мин Spring Boot — это отдельно от **15m** access-токена.

Задача db-scheduler периодически удаляет неиспользованные импорты (без связанного материала), старше срока хранения, вместе с исходным docx и промежуточными картинками в `ContentStorage`. Импорты, уже привязанные к материалу, и их файлы сохраняются.

## Нелокальное развёртывание (профиль `prod`)

Локальный `./gradlew bootRun` и стенд compose намеренно сохраняют значения для разработки (предзаполненный вход `admin`, необязательный секрет подписи, localhost для OAuth redirect). Для любого нелокального развёртывания включите опциональный профиль `prod`:

```bash
export SPRING_PROFILES_ACTIVE=prod
```

Обязательные переменные окружения (при отсутствии или неверном значении старт завершится с понятным сообщением):

| Переменная | Требование |
| --- | --- |
| `EDITORIAL_FILES_SIGNING_SECRET` | Не короче 32 символов |
| `EDITORIAL_LLM_ENCRYPTION_PASSWORD` | Не короче 32 символов (шифрование BYOK API-ключей; см. `ProdDeploymentRequirements`) |
| `EDITORIAL_SPA_REDIRECT_URIS` | HTTPS callback URL SPA, через запятую при нескольких |
| `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS` | HTTPS URL после выхода |

Опционально: `EDITORIAL_SEED_ENABLED=true` только если нужны демо-редакция и пользователи первого среза (с `prod` по умолчанию выключено). Форма входа Jmix при активном `prod` не предзаполняется.

См. также [deploy/README.ru.md](../deploy/README.ru.md) (compose — локальный стенд и не включает `prod`).

| Переменная / свойство | По умолчанию | Назначение |
| --- | --- | --- |
| `editorial.imports.unused-retention` / `EDITORIAL_IMPORTS_UNUSED_RETENTION` | `7d` | Удалять неиспользованные импорты старше этого срока |
| `editorial.imports.cleanup-interval` / `EDITORIAL_IMPORTS_CLEANUP_INTERVAL` | `6h` | Как часто запускается очистка неиспользованных импортов |

Приёмочные тесты используют синтетическую фикстуру из `src/test/resources/fixtures` (см. README рядом); реальные документы в репозиторий не попадают. Дизайн: [import-export.md](../docs/architecture/import-export.md).
