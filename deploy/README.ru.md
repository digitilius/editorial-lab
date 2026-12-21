# Развёртывание: локальный стенд

[English version](README.md)

`compose.yaml` поднимает весь стенд Editorial Lab на одной машине для разработки: приложение, его PostgreSQL 16, сервис `flowable-engine` (`ghcr.io/digitilius/flowable-engine:0.2.0`, версия зафиксирована) и собственный PostgreSQL 17 движка, плюс **Flowset Control** (`ghcr.io/digitilius/flowset-control-community:0.1.0-flowable`, версия зафиксирована) с PostgreSQL 16 для его метаданных. Образ приложения собирается из `deploy/Dockerfile`. Движок шлёт вебхуки задач на `http://app:8090/engine/webhooks` с общим `EDITORIAL_ENGINE_WEBHOOK_SECRET` из `.env`.

## Запуск

Нужен Docker с Compose v2. Команды выполняйте из этого каталога.

Сборка образа приложения тянет `jmix-sse` и `digitilius-llm-connection` из GitHub Packages; нужен токен со scope `read:packages`. Экспортируйте имя пользователя GitHub и токен в оболочке (не кладите их в `.env`, если не готовы случайно закоммитить секрет):

```bash
export GPR_USER=<имя пользователя GitHub>
export GPR_TOKEN=<токен с read:packages>
```

Далее:

```bash
cp .env.example .env              # один раз; .env не попадает в git
docker compose up -d --build --wait
```

Проверка:

```bash
curl http://127.0.0.1:8090/actuator/health   # {"groups":["liveness","readiness"],"status":"UP"}
curl http://127.0.0.1:8086/actuator/health   # движок, тот же ответ
curl http://127.0.0.1:8081/actuator/health   # Flowset Control (по умолчанию `${FLOWSET_CONTROL_PORT:-8081}`)
```

Откройте редакционное приложение на <http://localhost:3000> и войдите одним из пользователей первого среза (`anna`, `masha`; пароли из `.env`). Используйте `localhost`, а не `127.0.0.1`: адреса возврата OAuth у SPA зарегистрированы на `localhost`.

Админка Jmix остаётся на <http://127.0.0.1:8090> (`admin` / `admin`, пользователь только для разработки).

Остановить стенд: `docker compose down`; с `-v` удалятся и тома с данными (`app-pgdata`, `app-files`, `engine-pgdata`, `flowset-control-pgdata`).

Загруженные и сгенерированные файлы (импорт, медиа, экспорт) хранятся в томе Docker `app-files`, смонтированном в контейнере приложения в `/app/files`.

## Сервисы и порты

| Сервис | Образ | Порт на хосте (по умолчанию) | Переменная |
| --- | --- | --- | --- |
| `web` | собирается из `deploy/web.Dockerfile` (nginx с SPA) | 3000 | `EDITORIAL_WEB_PORT` |
| `app` | собирается из `deploy/Dockerfile` | 8090 | `EDITORIAL_APP_PORT` |
| `app-db` | `postgres:16` | 5438 | `EDITORIAL_DB_PORT` |
| `engine` | `ghcr.io/digitilius/flowable-engine:0.2.0` | 8086 | `EDITORIAL_ENGINE_PORT` |
| `engine-db` | `postgres:17` | не публикуется | нет |
| `flowset-control` | `ghcr.io/digitilius/flowset-control-community:0.1.0-flowable` | 8081 | `FLOWSET_CONTROL_PORT` |
| `flowset-control-db` | `postgres:16` | не публикуется | нет |

Все опубликованные порты привязаны только к `127.0.0.1`. Значения по умолчанию обходят порты, которые обычно заняты на машине разработчика (5432–5437, 8080, 8085). Базы `engine-db` и `flowset-control-db` доступны только из сети compose. У каждого сервиса есть проверка здоровья, зависимый сервис стартует только после того, как его база стала healthy.

## Настройка

Этот стенд compose предназначен **только для локальной разработки**; он **не** задаёт `SPRING_PROFILES_ACTIVE=prod`. Для нелокальных развёртываний используйте `SPRING_PROFILES_ACTIVE=prod` и обязательные переменные из [backend/README.ru.md](../backend/README.ru.md#нелокальное-развёртывание-профиль-prod) (`EDITORIAL_FILES_SIGNING_SECRET`, HTTPS `EDITORIAL_SPA_REDIRECT_URIS`, `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS`).

Все значения берутся из `deploy/.env` (копия `.env.example`). В примере только значения для разработки: перед любым нелокальным использованием смените все пароли.

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `EDITORIAL_WEB_PORT`, `EDITORIAL_APP_PORT`, `EDITORIAL_DB_PORT`, `EDITORIAL_ENGINE_PORT`, `FLOWSET_CONTROL_PORT` | 3000, 8090, 5438, 8086, 8081 | порты на `127.0.0.1` на хосте, см. выше; адреса возврата SPA следуют за `EDITORIAL_WEB_PORT` |
| `EDITORIAL_DB_PASSWORD` | `editlab` | пароль базы приложения |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | секрет временного OAuth-клиента |
| `EDITORIAL_FILES_SIGNING_SECRET` | пусто (случайный ключ) | HMAC-ключ подписанных ссылок на картинки и экспорт, не короче 32 символов; без него ссылки ломаются при перезапуске |
| `ENGINE_DB_PASSWORD` | `flowable` | пароль базы движка |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / обязателен | REST-учётная запись приложения |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / обязателен | REST-учётная запись администратора движка |
| `ENGINE_HISTORY_LEVEL` | `audit` | уровень истории Flowable |
| `EDITORIAL_ENGINE_WEBHOOK_SECRET` | `dev-engine-webhook-secret` | Секрет HMAC для `POST /engine/webhooks`; должен совпадать у `app` и `engine` |
| `FLOWSET_CONTROL_DB_PASSWORD` | `flowsetcontrol` | пароль PostgreSQL Flowset Control |
| `FLOWSET_CONTROL_UI_USERNAME` / `FLOWSET_CONTROL_UI_PASSWORD` | `flowset` / обязателен | вход в UI Flowset Control |
| `EDITORIAL_SESSION_TIMEOUT` | `12h` (дефолт в приложении) | Если задано — передаётся в контейнер `app`; срок жизни cookie `JSESSIONID` для перезагрузки SPA / тихого authorize |

У `ENGINE_APP_PASSWORD`, `ENGINE_ADMIN_PASSWORD` и `FLOWSET_CONTROL_UI_PASSWORD` значений по умолчанию нет: без них `docker compose` останавливается с сообщением. Приложение обращается к движку по `http://engine:8080` под учёткой `ENGINE_APP_USER`, при старте деплоит определения процессов и запускает процесс для каждого нового материала; оно стартует, когда движок здоров, но продолжает работать, если движок упал. Привязка движка Flowable в Flowset Control использует уже заданные `ENGINE_ADMIN_USER` и `ENGINE_ADMIN_PASSWORD` из `.env` (см. ниже); отдельных переменных compose для этой связи нет.

Для сборки через Gradle на хосте тот же токен можно держать в `~/.gradle/gradle.properties` как `gpr.user` / `gpr.key` или в `GITHUB_ACTOR` / `GITHUB_TOKEN`; см. корневой [README.ru.md](../README.ru.md#сборка-и-тесты).

## Подключение к модели (блоки проверок)

Блоки `style.stamps` (волна 1), `requirements.coverage` и `facts.sources` (волна 2) вызывают модели через LLM-шлюз ([`docs/track-4-status.ru.md`](../docs/track-4-status.ru.md), часть 2). Нужно **хотя бы одно** активное подключение:

- **Платформа:** админка Jmix на <http://127.0.0.1:8090> → «Подключения к моделям» (админ платформы). API-ключи шифруются `EDITORIAL_LLM_ENCRYPTION_PASSWORD` (`digitilius.llm.encryption-password`); в compose используется dev-значение из `application.properties`. Для нелокального развёртывания — не короче 32 символов ([`backend/README.md`](../backend/README.md#non-local-deployment-prod-profile), комментарий в [`deploy/.env.example`](.env.example)).
- **BYOK редакции:** редактор через `GET/PUT /api/v1/offices/{id}/model-connection` (часть 1 в [`docs/track-4-status.ru.md`](../docs/track-4-status.ru.md)).

Без разрешённого подключения LLM-блоки падают с понятной ошибкой в отчёте блока. Провал прогона волны 2 держит «Готов к выпуску», пока редактор не сделает override с причиной; провал `style.stamps` не роняет прогон STYLE волны 1. Платформенные промпты проверок (`check.style_stamps`, `check.requirements`, `check.facts_inventory`, `check.facts_sources`) сидируются при старте приложения (`PlatformCheckPromptSeeder`); вручную настраивать промпты для стандартных блоков не нужно.

## Flowset Control

Flowset Control — веб-консоль для наблюдения и управления движком Flowable. Для повседневной разработки приложения она необязательна, но завершает локальную операционную историю трека 5.

В compose используется зафиксированный публичный образ **`ghcr.io/digitilius/flowset-control-community:0.1.0-flowable`** (никогда `latest`), собранный из [github.com/digitilius/flowset-control-community](https://github.com/digitilius/flowset-control-community), тег **v0.1.0-flowable**.

Откройте `http://127.0.0.1:<FLOWSET_CONTROL_PORT>` (по умолчанию **8081**, только **127.0.0.1**). Войдите с `FLOWSET_CONTROL_UI_USERNAME` и `FLOWSET_CONTROL_UI_PASSWORD` из `.env`.

После первого входа один раз зарегистрируйте движок в UI (не через переменные compose):

- Тип движка: **Flowable**
- Базовый URL (из сети compose): **`http://engine:8080/process-api`**
- Аутентификация: **HTTP Basic**
- Имя и пароль: **`ENGINE_ADMIN_USER`** и **`ENGINE_ADMIN_PASSWORD`** из `deploy/.env` (админская REST-учётка движка; уровень истории `audit` уже задан на движке через `ENGINE_HISTORY_LEVEL`).
- **Не** используйте `http://127.0.0.1:8086` — Flowset Control вызывает движок из Docker, а не из браузера на хосте.

Метаданные Flowset хранятся в томе `flowset-control-pgdata`. Подключение к движку сохраняется в этой базе после настройки в UI и переживает перезапуск контейнера `flowset-control`; `docker compose down -v` всё стирает, и движок нужно зарегистрировать снова.

Сервис `flowset-control` стартует только после того, как `engine` и `flowset-control-db` стали healthy.

## SPA (web)

`web.Dockerfile` собирает `frontend/` на Node.js 22 и отдаёт `dist` через непривилегированный nginx на порту 8080 внутри контейнера. `nginx.conf` проксирует `/api`, `/oauth2` (кроме маршрута SPA `/oauth2/callback`), `/.well-known`, `/as-login` вместе с его стилями в `/aslogin/` и подписанные ссылки `/files/` на `app:8090` с заголовками `Host` браузера и `X-Forwarded-Proto`, поэтому API и сервер авторизации живут на origin SPA и ядру не нужен CORS. В приложении задано `server.forward-headers-strategy=native`: внешний TLS-терминатор должен передавать `X-Forwarded-Proto: https` (и обычно сохранять `Host`), чтобы issuer, редиректы и cookie сессии использовали HTTPS. Прямой доступ к ядру на `127.0.0.1:8090` по-прежнему доверяет forwarded-заголовкам — удобно для локального Jmix admin, но не публикуйте этот порт в интернет без доверенного прокси перед ядром. Потоки событий (`/api/v1/.../events`) не буферизуются. Файлы с хешем в `/assets/` кешируются на год, `index.html` не кешируется.

Образ `web` добавляет заголовки безопасности браузера только к статическим ответам SPA от nginx (`/`, клиентские маршруты, `/oauth2/callback` и `/assets/*`), а не к проксируемым путям API или сервера авторизации. Dev-сервер Vite (`localhost:5173`) эти заголовки не выставляет. На таких ответах:

- `Content-Security-Policy`: `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; font-src 'self' data:; frame-ancestors 'none'; object-src 'none'; base-uri 'self'; form-action 'self'` (`style-src 'unsafe-inline'` нужен для inline-стилей Mantine и TipTap)
- `X-Content-Type-Options: nosniff`
- `Referrer-Policy: no-referrer`
- `X-Frame-Options: DENY`

`/as-login` и `/aslogin/` намеренно без CSP SPA, чтобы страница входа сервера авторизации не ограничивалась этой политикой. Подписанные файлы в `/files/**` получают заголовки только от ядра (`default-src 'none'; sandbox`, плюс `nosniff` и `no-referrer`). Только для `/files/` access-лог nginx использует формат `noquery`: в строке пишется путь (`$uri`) без query-строки, поэтому параметры HMAC `exp` и `sig` не попадают в логи контейнера (остальные location остаются на `combined`). В редких строках **error**-лога nginx полный URI с query может всё же появиться; на внешнем TLS-прокси стоит применить тот же приём для access-логов. **HTTP Strict Transport Security** на этом контейнере не задаётся (plain HTTP); настройте HSTS на HTTPS-терминаторе перед стеком.

`EDITORIAL_SPA_REDIRECT_URIS` и `EDITORIAL_SPA_POST_LOGOUT_REDIRECT_URIS` приложения заданы в `compose.yaml`: порт web и dev-сервер Vite (`http://localhost:5173`), так что оба работают с одним стеком.

Перезагрузка SPA сбрасывает OAuth-токены в памяти; тихий повторный вход всё равно требует живой HTTP-сессии сервера авторизации (`JSESSIONID`, по умолчанию **12h** неактивности в `application.properties`). Переопределение — `EDITORIAL_SESSION_TIMEOUT` на сервисе **app**, не `web`.
