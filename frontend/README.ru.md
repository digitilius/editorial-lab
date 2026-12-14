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

Дев-сервер проксирует `/api`, `/oauth2`, `/.well-known` и `/as-login` на бэкенд. Маршрут SPA
`/oauth2/callback` обрабатывается самим фронтендом (прокси Vite пропускает его и отдаёт
`index.html`), остальные пути `/oauth2/*` уходят на authorization server. По умолчанию —
`http://localhost:8090` (локальный compose-стек из `deploy/`); адрес меняется переменной окружения
`EDITORIAL_LAB_BACKEND`:

```bash
EDITORIAL_LAB_BACKEND=http://127.0.0.1:8090 npm run dev
```

`changeOrigin` остаётся `false`, чтобы бэкенд видел origin SPA в заголовке `Host`.

## Клиент API

- `src/api/schema.d.ts` генерируется, руками не правится. После изменения `api/openapi.yaml`
  запустите `npm run generate:api` и закоммитьте результат.
- `src/api/client.ts` экспортирует `apiClient` (`openapi-fetch` с `baseUrl: "/api/v1"`),
  `setAccessTokenProvider` и `setUnauthorizedHandler`. Перед каждым запросом middleware спрашивает
  провайдер про access token (синхронно или асинхронно) и, если токен есть, добавляет
  `Authorization: Bearer <token>`. На ответ 401 клиент запрашивает у handler новый токен и один раз
  повторяет запрос; второй 401 возвращается как есть.
- `src/api/problem.ts` превращает ответы `application/problem+json` в `ApiError`; `unwrap`
  возвращает данные или бросает ошибку.
- Правило: фронтенд ходит в API только через сгенерированный клиент — никаких самодельных DTO и
  прямых вызовов `fetch`. Единственное исключение — эндпоинты OAuth2 (`/oauth2/token`,
  `/oauth2/revoke`) в `src/auth/oauth.ts`: их нет в контракте OpenAPI.

## Экраны

- `/` — «Мои действия»: задачи текущего пользователя (свои задачи и приёмка из пула редактора).
  Фильтры `office`, `state`, `deadlineBefore` хранятся в query-параметрах URL (ссылка воспроизводима,
  переживает перезагрузку). В строке — название материала (ссылка на `/articles/:id`), редакция,
  действие, состояние и срок; просроченный срок выделен.
- `/articles` — «Материалы»: доступные материалы с фильтрами `office`, `state`, `q` и `page` в URL.
  Страница в API нумеруется с 0, в интерфейсе — с 1 (размер страницы 20).
- `/articles/:id` — заглушка карточки материала (настоящая карточка — в следующих задачах).

## Живые обновления

`GET /api/v1/events` — поток Server-Sent Events для текущего пользователя. Это единственный вызов
API не через `openapi-fetch` (он не умеет стримить): клиент использует
`@microsoft/fetch-event-source`, а URL собирается из константы, типизированной через
сгенерированный `paths` (`/events` с префиксом `/api/v1`).

- Авторизация — заголовок `Authorization: Bearer`. Свой `fetch` на каждое (пере)подключение берёт
  свежий access token, поэтому после истечения токена переподключение идёт уже с обновлённым.
- На 401 клиент один раз вызывает single-flight refresh/recovery и переподключается; если сессию
  восстановить нельзя, он останавливается (дальше слой авторизации уводит на вход).
- Сервер закрывает поток при истечении access token; клиент считает закрытие повторяемым условием и
  переподключается.
- `Last-Event-ID` библиотека отправляет сама при повторных попытках (окно повтора на сервере —
  5 минут). После переподключения клиент перезапрашивает списки действий и материалов, чтобы
  покрыть события вне окна повтора.
- События: `action.created` инвалидирует действия; `article.changed` — действия, материалы и запрос
  затронутого материала. `chat.*`/`run.finished` на этих экранах игнорируются.

## Вход

- Поток: OAuth2 Authorization Code + PKCE (S256) через authorization server бэкенда. Публичный
  клиент `editorial-lab-spa` (переопределяется через `VITE_OAUTH_CLIENT_ID`), scope `api`.
- Токены (access + refresh) живут только в памяти модуля — никогда в `localStorage`,
  `sessionStorage`, cookie, URL или логах. Единственная запись в `sessionStorage` — pending login
  (`state`, `codeVerifier`, `returnTo`) между редиректом на `/oauth2/authorize` и callback; она
  удаляется при обработке callback и не содержит токенов.
- Refresh token ротируется. SPA держит один in-flight promise на refresh, чтобы параллельные
  вызовы разделяли один запрос и refresh token никогда не отправлялся дважды. При ошибке refresh
  (`invalid_grant`) токены очищаются, нужен новый вход.
- Проксируемые пути бэкенда: `/api`, `/oauth2` (кроме SPA-маршрута `/oauth2/callback`),
  `/.well-known`, `/as-login`.
- Logout отзывает refresh token, затем access token (best-effort), очищает локальное состояние
  токенов и переводит на `/signed-out`. Автоматического редиректа обратно на логин нет: сессия
  authorization server может быть ещё жива и тихо снова впустит пользователя.

## Создание материала

`/articles/new` (кнопка «Новый материал» на главной) создаёт материал в выбранной редакции (из
активных членств текущего пользователя; редакция по умолчанию подставляется).

- **Вставить текст**: выбирается формат — «Обычный текст» сохраняет каждую строку как есть,
  «Markdown» разбирается как при импорте файла (GitHub-flavoured markdown; картинки из вставки не
  переносятся).
- **Загрузить docx**: принимается файл `.docx` размером до 20 МБ. Файл загружается в
  `POST /imports`; клиент опрашивает `GET /imports/{id}` раз в секунду (до 60 секунд), пока импорт
  не станет `done` или `failed`. При `failed` показываются предупреждения, материал не создаётся;
  предупреждения успешного импорта показываются на странице-заглушке материала.

Проверки на клиенте (редакция, название, непустой текст / выбранный файл, расширение и размер
docx) показываются у полей; ошибки `application/problem+json` с сервера маппятся на те же поля.

## Заметки

- `openapi-typescript` объявляет peer-зависимость `typescript@^5.x`, а проект использует
  TypeScript 6; в `package.json` эта peer-зависимость переопределена на корневую версию
  TypeScript. Генератор на TypeScript 6 работает.
- Каждый рукописный `.ts`/`.tsx`/`.mjs`/`.js` файл начинается с двухстрочного SPDX-заголовка,
  его проверяет `npm run check:headers`.

## Лицензия

AGPL-3.0-only.
