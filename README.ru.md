# Digitilius Editorial Lab

[English version](README.md)

[![CI](https://github.com/digitilius/editorial-lab/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/digitilius/editorial-lab/actions/workflows/ci.yml)

Digitilius Editorial Lab — редакторская лаборатория, в которой люди и ИИ-агенты ведут тексты через один общий редакционный процесс. Текст приносит автор или редактор, дальше он проходит шаги процесса и автоматические проверки; редакционные решения принимает человек, а машина берёт на себя рутину и показывает проблемы.

**Статус:** ранняя разработка, шаг 1.1 (каркас) завершён. В репозитории есть каркас бэкенда на Jmix 3 с админкой, Docker-образ приложения, стенд docker compose (приложение, его база, сервис процессов `flowable-engine` и его база) и CI на GitHub Actions. Редакционные функции ещё не реализованы; проектный дизайн лежит в [`docs/`](docs/README.md).

## Структура репозитория

| Путь | Содержимое |
| --- | --- |
| [`backend/`](backend/README.ru.md) | Бэкенд на Jmix 3.1.1 (Spring Boot, Java 21, Gradle): админка, аддон Authorization Server, Liquibase, Actuator |
| [`deploy/`](deploy/README.ru.md) | [`Dockerfile`](deploy/Dockerfile) образа приложения и [`compose.yaml`](deploy/compose.yaml) локального стенда |
| [`docs/`](docs/README.md) | Проектный дизайн: скоуп, архитектура, модель данных, план реализации (пока на русском) |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml), [`.github/workflows/image.yml`](.github/workflows/image.yml) | Workflow CI |
| [`LICENSE`](LICENSE) | GNU Affero General Public License v3.0 |

## Соседние репозитории

- [digitilius/flowable-engine](https://github.com/digitilius/flowable-engine): внешний движок процессов (Apache-2.0), запускается из опубликованного образа `ghcr.io/digitilius/flowable-engine:0.2.0`. Локальный compose связывает живые вебхуки задач с приложением (`ENGINE_WEBHOOK_URL` / `EDITORIAL_ENGINE_WEBHOOK_SECRET`).
- [digitilius/jmix-sse](https://github.com/digitilius/jmix-sse): живые обновления по SSE (нужен начиная с шага 1.5).
- [digitilius/digitilius-llm-connection](https://github.com/digitilius/digitilius-llm-connection): подключения LLM BYOK (`online.digitilius:llm-connection-starter:0.2.1`).
- [digitilius/jmix-notify](https://github.com/digitilius/jmix-notify): уведомления.
- Доска задач: [Digitilius Editorial Lab](https://github.com/orgs/digitilius/projects/1).

## Быстрый старт

Нужен Docker с Compose v2. Из чистого клона:

```bash
cd deploy
cp .env.example .env              # один раз; .env не попадает в git
docker compose up -d --build --wait
```

Скопировать `.env.example` нужно обязательно: у `ENGINE_APP_PASSWORD` и `ENGINE_ADMIN_PASSWORD` нет значений по умолчанию, и без них `docker compose` останавливается.

Редакционное приложение (SPA) доступно на <http://localhost:3000>; входите пользователями сида `anna` или `masha`. Проверка первого среза описана в [docs/step-1.8-status.ru.md](docs/step-1.8-status.ru.md).

Быстрый старт администратора (приглашения знакомых): [docs/getting-started-admin.ru.md](docs/getting-started-admin.ru.md).

Админка Jmix доступна на <http://127.0.0.1:8090>; войдите как `admin` / `admin` (пользователь только для разработки). Проверить состояние сервисов можно так:

```bash
curl http://127.0.0.1:8090/actuator/health   # {"groups":["liveness","readiness"],"status":"UP"}
curl http://127.0.0.1:8086/actuator/health   # движок, тот же ответ
```

Остановить стенд: `docker compose down` (с `-v` удалятся и тома с данными). Порты, сервисы и подробности описаны в [deploy/README.ru.md](deploy/README.ru.md).

Как запустить бэкенд через Gradle с локальным PostgreSQL, рассказано в [backend/README.ru.md](backend/README.ru.md).

## Переменные окружения

Все настройки compose берутся из `deploy/.env`, копии [`deploy/.env.example`](deploy/.env.example). В примере только значения для разработки: перед любым нелокальным использованием смените все пароли.

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `EDITORIAL_APP_PORT` | 8090 | порт приложения на хосте |
| `EDITORIAL_DB_PORT` | 5438 | порт базы приложения на хосте |
| `EDITORIAL_ENGINE_PORT` | 8086 | порт движка на хосте |
| `EDITORIAL_DB_PASSWORD` | `editlab` | пароль базы приложения |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | секрет временного OAuth-клиента |
| `ENGINE_DB_PASSWORD` | `flowable` | пароль базы движка |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / обязателен | REST-учётная запись приложения |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / обязателен | REST-учётная запись администратора движка |
| `ENGINE_HISTORY_LEVEL` | `audit` | уровень истории Flowable |

Все опубликованные порты привязаны только к `127.0.0.1`, база движка на хост не публикуется. Сам бэкенд читает `EDITORIAL_DB_URL`, `EDITORIAL_DB_USER`, `EDITORIAL_DB_PASSWORD`, `SERVER_PORT` и `EDITORIAL_BOOTSTRAP_CLIENT_SECRET`, см. [backend/README.ru.md](backend/README.ru.md).

## Сборка и тесты

Бэкенд собирается Gradle wrapper, нужна Java 21. Он тянет [`jmix-sse`](https://github.com/digitilius/jmix-sse) и [`digitilius-llm-connection`](https://github.com/digitilius/digitilius-llm-connection) из GitHub Packages (`com.digitilius:jmix-sse-starter`, `online.digitilius:llm-connection-starter:0.2.1`). Одного токена хватает на оба репозитория. Даже для публичного пакета нужен токен со scope `read:packages`. Укажите имя пользователя GitHub и токен в `~/.gradle/gradle.properties`:

```properties
gpr.user=<имя пользователя GitHub>
gpr.key=<токен с read:packages>
```

Либо экспортируйте `GITHUB_ACTOR` и `GITHUB_TOKEN`. Без учётных данных сборка останавливается с понятным сообщением, а не с HTTP 401.

```bash
cd backend
./gradlew build          # компиляция, spotlessCheck (заголовки лицензии), тесты
./gradlew spotlessApply  # проставить недостающие заголовки лицензии
```

Тесты идут на HSQLDB в памяти, сервер БД не нужен.

Образ приложения собирается из корня репозитория (для GitHub Packages — секреты BuildKit, не build args):

```bash
export GPR_USER=<имя пользователя GitHub>
export GPR_TOKEN=<токен с read:packages>
DOCKER_BUILDKIT=1 docker build -f deploy/Dockerfile --secret id=gpr_user,env=GPR_USER --secret id=gpr_key,env=GPR_TOKEN -t editorial-lab-app .
```

Для `docker compose up --build` экспортируйте те же `GPR_USER` и `GPR_TOKEN`; см. [deploy/README.ru.md](deploy/README.ru.md).

## CI

[CI на GitHub Actions](.github/workflows/ci.yml) запускается на каждом pull request и при push в `main`. Он собирает бэкенд командой `./gradlew build`, куда входят проверка заголовков лицензии Spotless и тесты, и проверяет `api/openapi.yaml` через Redocly. Образ приложения собирается в отдельном workflow [`image.yml`](.github/workflows/image.yml) из `deploy/Dockerfile` (без публикации), там же выводится размер образа. Этот workflow запускается, только если изменились файлы, влияющие на образ: `backend/`, `deploy/`, `api/`, `LICENSE` или сам workflow. Правки одной лишь документации, например README или `docs/`, его не запускают. Job `frontend` проверяет заголовки лицензии, линт, типы, тесты и сборку SPA из `frontend/` на Node 22 и следит, чтобы сгенерированные типы API совпадали с `api/openapi.yaml`.

## Лицензия

Editorial Lab распространяется по лицензии [GNU Affero General Public License v3.0 only](LICENSE) (`AGPL-3.0-only`). Copyright 2026 Stanislav Makarov and contributors.

В каждом исходном файле стоит заголовок лицензии из двух строк:

```
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only
```

Заголовок проверяет Spotless (при `./gradlew build`); недостающие заголовки проставляет `./gradlew spotlessApply`.
