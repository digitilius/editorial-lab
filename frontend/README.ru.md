# Фронтенд Editorial Lab

[English version](README.md)

SPA Editorial Lab: React + TypeScript на Vite, компоненты Mantine, маршрутизация React Router,
данные с сервера через TanStack Query и типизированный клиент API, сгенерированный из
[`../api/openapi.yaml`](../api/openapi.yaml). Проектные решения — в
[`../docs/architecture/frontend.md`](../docs/architecture/frontend.md).

## Стек

- React 19 + TypeScript (strict), сборка Vite.
- Mantine 9 (`@mantine/core`, `@mantine/hooks`) — компоненты.
- React Router 7 — маршрутизация.
- TanStack Query 5 — данные с сервера.
- Клиент API: `openapi-fetch` поверх типов от `openapi-typescript`.
- Тесты: Vitest + Testing Library на jsdom.
- Линт: ESLint 9 (flat config) с `typescript-eslint` и `eslint-plugin-react-hooks`.

## Требования

- Node.js 22 или новее (`engines.node` — `>=22`).
- npm (lock-файл коммитится).

## Команды

Из каталога `frontend/`:

| Команда | Что делает |
| --- | --- |
| `npm install` | Устанавливает зависимости по `package-lock.json`. |
| `npm run dev` | Дев-сервер Vite на <http://localhost:5173>. |
| `npm run build` | Проверка типов (`tsc -b`), затем сборка в `dist/`. |
| `npm run preview` | Показывает собранный бандл локально. |
| `npm run lint` | ESLint по проекту. |
| `npm run typecheck` | Проверка типов приложения и конфигов без записи файлов. |
| `npm test` | Однократный прогон Vitest. |
| `npm run generate:api` | Пересобирает `src/api/schema.d.ts` из `../api/openapi.yaml`. |
| `npm run check:headers` | Проверяет лицензионный заголовок в каждом рукописном файле. |

## Прокси к бэкенду

Дев-сервер проксирует `/api`, `/oauth2` и `/.well-known` на бэкенд. По умолчанию —
`http://localhost:8090` (локальный compose-стек из `deploy/`); адрес меняется переменной окружения
`EDITORIAL_LAB_BACKEND`:

```bash
EDITORIAL_LAB_BACKEND=http://127.0.0.1:8090 npm run dev
```

`changeOrigin` остаётся `false`, чтобы бэкенд видел origin SPA в заголовке `Host`.

## Клиент API

- `src/api/schema.d.ts` генерируется, руками не правится. После изменения `api/openapi.yaml`
  запустите `npm run generate:api` и закоммитьте результат.
- `src/api/client.ts` экспортирует `apiClient` (`openapi-fetch` с `baseUrl: "/api/v1"`) и
  `setAccessTokenProvider`. Перед каждым запросом middleware спрашивает провайдер про access token
  и, если токен есть, добавляет `Authorization: Bearer <token>`. Access и refresh token живут
  только в памяти — никогда в `localStorage` или `sessionStorage`. Настоящий OAuth2-провайдер
  появится в задаче 1.8.2.
- `src/api/problem.ts` превращает ответы `application/problem+json` в `ApiError`; `unwrap`
  возвращает данные или бросает ошибку.
- Правило: фронтенд ходит в API только через сгенерированный клиент — никаких самодельных DTO и
  прямых вызовов `fetch`.

## Заметки

- `openapi-typescript` объявляет peer-зависимость `typescript@^5.x`, а проект использует
  TypeScript 6; в `package.json` эта peer-зависимость переопределена на корневую версию
  TypeScript. Генератор на TypeScript 6 работает.
- Каждый рукописный `.ts`/`.tsx`/`.mjs`/`.js` файл начинается с двухстрочного SPDX-заголовка,
  его проверяет `npm run check:headers`.

## Лицензия

AGPL-3.0-only.
