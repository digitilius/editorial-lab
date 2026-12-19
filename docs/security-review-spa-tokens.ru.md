# Предрелизное ревью безопасности: токены SPA (OAuth2) и подписанные ссылки на файлы (#35)

[English version](security-review-spa-tokens.md)

Ревью безопасности по задаче [#35](https://github.com/digitilius/editorial-lab/issues/35), проведённое по состоянию `main` (`9baa909`, 2026-12-17). Охватывает поток OAuth2 PKCE публичного SPA-клиента, кастомные расширения Jmix Authorization Server, ротацию и reuse detection refresh-токенов, сроки жизни токенов и сессии, same-origin проксирование (CORS), выход из системы, подписанные ссылки `/files/**` (из #82) и выбор между refresh-токенами с ротацией и BFF.

Статус: **статусы находок согласованы Станиславом 2026-12-18**. Оставляем PKCE, токены в памяти и refresh-токены с ротацией, без BFF. До релиза исправляем F2, F3, F4 и F5. F1 отложен. Предрелизные issues в этом PR не заводятся.

## Итоговый вердикт

Базовая архитектура (Authorization Code + PKCE S256, непрозрачные reference-токены, хранение токенов только в памяти SPA, ротация refresh-токенов с SHA-256 reuse detection, единый origin без CORS на бэкенде, HMAC-SHA256 для `/files/**` со строгими заголовками) достаточна для MVP и первого релиза. Согласованные статусы: до релиза исправить F2, F4 и F5, F3 — до любого нелокального запуска; F1 отложен.

1. **F1 (High):** выход отзывает токены, но не завершает HTTP-сессию Authorization Server (`JSESSIONID`), поэтому повторный вход происходит молча без пароля.
2. **F2 (High):** `RefreshTokenReuseDetectingAuthorizationService.save()` не атомарен; параллельные запросы на обновление с одним refresh-токеном могут обойти reuse detection или упасть с `500` из-за конфликта первичного ключа `EDITLAB_ROTATED_REFRESH_TOKEN`.
3. **F3 (High):** в базовом `application.properties` лежат dev-креды (`ui.login.defaultUsername`/`defaultPassword=admin`), а пустой `EDITORIAL_FILES_SIGNING_SECRET` тихо подменяется случайным ключом (fail-open).
4. **F4 (High):** ни `deploy/nginx.conf`, ни `frontend/vite.config.ts` не проксируют `/files/`, поэтому same-origin ссылки на файлы попадают в fallback `index.html`; не задан `server.forward-headers-strategy`, что ломает определение HTTPS и флаг `Secure` у cookie за TLS-прокси.
5. **F5 (Medium):** `deploy/nginx.conf` не выставляет браузерные заголовки безопасности (`Content-Security-Policy`, `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors`), оставляя токены в памяти JS без защиты CSP от XSS.

## Что проверено и реализовано корректно

- **PKCE S256 и проверка `state`:** на сервере включён `require-proof-key=true` (`application.properties:64`); отсутствующий или неверный `code_verifier` отклоняется с `invalid_grant` (`PublicClientGrantAuthenticationConverter.java:61-67`, покрыто `AuthorizationServerPkceTest`). SPA генерирует 256-битный `code_verifier` и 128-битный `state` через `crypto.getRandomValues` (`frontend/src/auth/pkce.ts:12-29`), хранит состояние незавершённого входа в `sessionStorage` только до callback и сразу удаляет (`pendingLogin.ts:28-33`), сверяет `state` (`oauth.ts:120-123`) и ограничивает путь возврата своим origin (`safeReturnPath`, `oauth.ts:105-107`).
- **Токены только в памяти:** `frontend/src/auth/tokenStore.ts` держит `accessToken`, `refreshToken` и `expiresAt` только в переменной модуля. В `localStorage` и `sessionStorage` токены не попадают (проверено по всему `frontend/src/` и тестом `oauth.test.ts:188-197`). Вызовов `dangerouslySetInnerHTML` и `innerHTML` в `frontend/src/` нет.
- **Непрозрачные reference-токены:** `access-token-format=reference` (`application.properties:66`), хранятся в БД через Jmix `OAuth2AuthorizationService` (`io/jmix/authserver/liquibase/changelog.xml`). Отзыв действует немедленно; SSE-поток читает срок действия access-токена из хранилища авторизаций (`AccessTokenSupport.java:34-41`).
- **Энтропия refresh-токена и single-flight на клиенте:** `PublicClientRefreshTokenGenerator.java:28-29` генерирует 96 случайных байт (768 бит) в base64url; `reuse-refresh-tokens=false` (`application.properties:70`). В SPA `refreshInFlight` (`oauth.ts:139-169`) и `recoverAccessToken` (`oauth.ts:192-203`) склеивают одновременные обновления и восстановление после 401 в пределах вкладки.
- **Единый origin без CORS:** Vite (`frontend/vite.config.ts`) и nginx в compose (`deploy/nginx.conf`) проксируют API и Authorization Server на origin SPA; CORS на бэкенде не включён.
- **Криптография и валидация подписанных файлов:** `SignedUrlService.java` подписывает `kind\nid\nexp` через HMAC-SHA256, сравнивает подпись за постоянное время (`MessageDigest.isEqual`) и требует минимум 32 символа, если секрет задан. `SignedFileController.java:90-96` отдаёт `X-Content-Type-Options: nosniff`, `Content-Security-Policy: default-src 'none'; sandbox`, `Referrer-Policy: no-referrer` и `Cache-Control: private`. `MediaService.java:51-52` проверяет magic bytes и пропускает только `png`, `jpeg`, `gif`, `webp` (без SVG/HTML).

## Реестр находок

Согласованные статусы по критериям `#35`: **Исправить до релиза**, **Принять** или **Отложить**.

| ID | Критичность | Область | Находка | Статус |
| --- | --- | --- | --- | --- |
| F1 | High | Выход | Выход отзывает токены, но не завершает сессию Authorization Server (`JSESSIONID`) | Отложить (решение 2026-12-14: завершение сессии AS в срез не входит) |
| F2 | High | Reuse detection | Гонка при параллельном refresh в `RefreshTokenReuseDetectingAuthorizationService.save()` и очистка по `EXPIRES_AT` без индекса | Исправить до релиза |
| F3 | High | Конфиг релиза | Fail-open `EDITORIAL_FILES_SIGNING_SECRET`, предзаполненные `admin/admin` в базовом `application.properties`, dev redirect URI | Исправить до любого нелокального запуска |
| F4 | High | Прокси / TLS | Нет проксирования `/files/` в `nginx.conf` и `vite.config.ts`; нет `server.forward-headers-strategy` и настроек `Secure` cookie | Исправить до релиза |
| F5 | Medium | Защита от XSS | Нет CSP и заголовков безопасности браузера на SPA в `deploy/nginx.conf` | Исправить до релиза |
| F6 | Medium | Публичный клиент / лимиты | Мелкое ужесточение кастомного OAuth2-конвертера/провайдера/генератора; нет теста против обхода для confidential-клиента; нет rate limit на `/as-login` и `/oauth2/*` | Мелочи конвертера отложить; регрессионный тест можно добавить; rate limit — до публикации в интернет |
| F7 | Medium | Подписанные `/files/**` | Ссылки без Bearer действуют до `exp`; `sig` в access-логах (смягчено #238); TTL 15 мин для одноразовых экспортов | Принятый дизайн; `Referrer-Policy: no-referrer` (F5 + ядро) и access-логи `/files/` без query (#238); TTL экспорта без изменений |
| F8 | Low | Сроки жизни | Refresh-токен в памяти `7d` против не заданного `server.servlet.session.timeout` (30 мин по умолчанию) даёт неожиданный релогин при F5 | Задать таймаут сессии до релиза; refresh `7d` не сокращать |
| F9 | Low | Security chain | `EditorialLabSecurityConfiguration` безусловно открывает `/public/**` и `/v3/api-docs/**` | Отложить (почистить до релиза) |
| F10 | Low | Краевые случаи SPA | Фолбэк `storeTokenResponse` на `previousRefreshToken`; сырой `error` из query в `CallbackPage`; проверка `\` в `safeReturnPath` | Отложить (мелкий hardening PR) |

## Подробный разбор находок

### F1 [High]: выход не завершает сессию Authorization Server
- **Где:** `frontend/src/auth/AuthProvider.tsx:47-53`, `frontend/src/auth/oauth.ts:221-233`, `deploy/nginx.conf`, `backend/src/main/resources/application.properties:62`.
- **Проблема:** `oauth.logout()` отзывает `refresh_token` и `access_token` через `/oauth2/revoke`, очищает память и переходит на `/signed-out`, но HTTP-сессия Jmix Authorization Server (`JSESSIONID`) остаётся активной. Нажатие «Войти снова» или открытие `/` сразу выдаёт новые токены через `/oauth2/authorize` без запроса пароля (и не даёт сменить пользователя без очистки cookie). `post-logout-redirect-uris` уже прописан в `application.properties:62`, но ни один logout-эндпоинт AS не вызывается и не проксируется в `nginx.conf`.
- **Предложенное исправление (статус: отложить):** завершать сессию AS при выходе (через OIDC RP-initiated logout `/connect/logout` со scope `openid` и `id_token_hint`, либо через отдельный защищённый от CSRF logout-эндпоинт на бэкенде, проксируемый nginx, который инвалидирует `JSESSIONID`, очищает cookie и редиректит на `/signed-out`).

### F2 [High]: гонка в детекторе повторного использования refresh-токена
- **Где:** `backend/src/main/java/com/digitilius/editoriallab/security/oauth2/RefreshTokenReuseDetectingAuthorizationService.java:46-55, 82-90`, `backend/src/main/resources/com/digitilius/editoriallab/liquibase/changelog/090-create-rotated-refresh-token.xml:12-26`.
- **Проблема:** `save()` выполняет `delegate.findById(id)` -> `delegate.save(authorization)` -> `INSERT INTO EDITLAB_ROTATED_REFRESH_TOKEN` без транзакции и блокировки. Если злоумышленник и легитимный клиент (или два сетевых повтора) одновременно предъявят один refresh-токен, оба успеют пройти `delegate.findByToken()` до сохранения ротации. Оба выпустят новые токены; второй `save()` либо не сработает на отзыв, либо упадёт с конфликтом первичного ключа по `TOKEN_HASH` (`500 Internal Server Error`) вместо отзыва всей авторизации. Кроме того, строка 87 на каждый refresh выполняет `DELETE FROM EDITLAB_ROTATED_REFRESH_TOKEN WHERE EXPIRES_AT < ?` без индекса на `EXPIRES_AT`.
- **Исправление до релиза:** сериализовать ротацию в рамках авторизации (блокировка строки авторизации через `SELECT ... FOR UPDATE` или оптимистическая блокировка внутри `@Transactional`, идемпотентная вставка / отзыв при конфликте), добавить индекс по `EXPIRES_AT` (или вынести очистку в фоновую задачу) и добавить тест на параллельный refresh в `AuthorizationServerPkceTest`.

### F3 [High]: fail-open секрет подписи и dev-настройки в базовом конфиге
- **Где:** `backend/src/main/java/com/digitilius/editoriallab/files/SignedUrlService.java:107-114`, `backend/src/main/resources/application.properties:16-17, 61-62, 87, 110`, `deploy/compose.yaml:55-63`.
- **Проблема:**
  1. При пустом `EDITORIAL_FILES_SIGNING_SECRET` `SignedUrlService` лишь пишет warning и генерирует случайный ключ, из-за чего ссылки тихо ломаются после рестарта и между репликами.
  2. `ui.login.defaultUsername=admin` и `ui.login.defaultPassword=admin` лежат в основном `application.properties`, который попадает в продакшен-JAR; там же по умолчанию включён `editorial.seed.enabled=true`.
  3. Дефолтный `EDITORIAL_SPA_REDIRECT_URIS` указывает на HTTP `localhost:5173`, а `deploy/compose.yaml` всегда добавляет `http://localhost:5173/oauth2/callback`.
- **Исправление до релиза:** вынести локальные дефолты в `application-dev.properties` (или завести профиль `prod`), в котором пустой `EDITORIAL_FILES_SIGNING_SECRET` валит старт, предзаполнение логина и демо-сид выключены, а `EDITORIAL_SPA_REDIRECT_URIS` и `EDITORIAL_FILES_PUBLIC_BASE_URL` обязаны быть заданы явно по HTTPS.

### F4 [High]: нет проксирования `/files/` и настройки forwarded-заголовков / `Secure` cookie
- **Где:** `deploy/nginx.conf`, `frontend/vite.config.ts`, `backend/src/main/java/com/digitilius/editoriallab/files/SignedUrlService.java:91-101`, `backend/src/main/resources/application.properties`.
- **Проблема:**
  1. И `deploy/nginx.conf`, и `frontend/vite.config.ts` проксируют `/api/`, `/oauth2/`, `/.well-known/` и `/as-login` (`/aslogin/`), но **не проксируют `/files/`**. При пустом `EDITORIAL_FILES_PUBLIC_BASE_URL` `SignedUrlService` строит ссылку от заголовка `Host` (`http://localhost:3000/files/media/...`), и nginx отдаёт `index.html` вместо картинки или экспорта.
  2. В `application.properties` не задан `server.forward-headers-strategy` (`framework` или `native`), поэтому за TLS-прокси Spring игнорирует `X-Forwarded-Proto: https`. В результате issuer/редиректы AS и подписанные URL формируются с `http://`, а cookie `JSESSIONID` не получает флаг `Secure`.
- **Исправление до релиза:** проксировать `/files/` в `deploy/nginx.conf` и `frontend/vite.config.ts`; настроить `server.forward-headers-strategy` для доверенного прокси и включить `server.servlet.session.cookie.secure=true`, `http-only=true`, `same-site=lax` в продакшен-профиле.

### F5 [Medium]: нет CSP и браузерных заголовков безопасности на SPA
- **Где:** `deploy/nginx.conf:13-72`, `frontend/index.html`.
- **Проблема:** так как `access_token` и `refresh_token` живут в памяти JS, XSS — главный вектор атаки. `SignedFileController` выставляет строгие заголовки на `/files/**`, но `nginx.conf` не отдаёт никаких защитных заголовков на HTML и ассеты SPA.
- **Исправление до релиза:** добавить заголовки в `nginx.conf`:
  - `Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'self'` (ужесточить `style-src`, если Mantine позволит отказаться от `'unsafe-inline'`).
  - `X-Content-Type-Options: nosniff`
  - `Referrer-Policy: no-referrer`
  - `Strict-Transport-Security` на TLS-терминаторе.

### F6 [Medium]: hardening публичного клиента, недостающий регрессионный тест и rate limit
- **Где:** `PublicClientGrantAuthenticationConverter.java:56-73`, `PublicClientGrantAuthenticationProvider.java:39-70`, `PublicClientRefreshTokenGenerator.java:34-42`, `AuthorizationServerPkceTest.java`.
- **Проблема:**
  - `PublicClientGrantAuthenticationConverter` проверяет точный путь `/oauth2/revoke` для отзыва, но для `grant_type=refresh_token` срабатывает на любом POST-пути цепочки AS (сейчас безопасно, так как `grant_type` обрабатывает только `/oauth2/token`, но явная проверка `/oauth2/token` чище).
  - `PublicClientGrantAuthenticationProvider` возвращает разные описания ошибок (`client_id` / `authentication_method` / `grant_type`); лучше отдавать общее описание `invalid_client`.
  - `PublicClientRefreshTokenGenerator.generate()` не проверяет явно `context.getRegisteredClient().getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)` (полагается на вызывающий код Spring Authorization Server).
  - В `AuthorizationServerPkceTest` нет теста, подтверждающего, что confidential-клиент (`client_secret_basic` / `client_secret_post`) не может аутентифицироваться одним `client_id` на `/oauth2/token` или `/oauth2/revoke` (строка 49 провайдера сейчас это блокирует, но нужен регрессионный тест).
  - На `/as-login`, `/oauth2/token` и `/oauth2/revoke` нет rate limiting (нужно включить на обратном прокси до публичного запуска).

### F7 [Medium]: компромиссы подписанных ссылок `/files/**` (предпосылка из #82)
- **Где:** `SignedUrlService.java`, `SignedFileController.java`, `FilesProperties.java`, `MediaApiService.java`, `ExportApiService.java`, `frontend/src/editor/mediaImageView.tsx`.
- **Оценка:**
  - **Принятый дизайн:** HMAC-ссылки без Bearer нужны для тегов `<img>` и обычного скачивания файлов браузером и совпадают с будущими S3 presigned URL (`docs/architecture/file-storage.md`). Изоляция редакций проверяется в момент выдачи ссылки через защищённый `DataManager` в `MediaService` / `ExportService`; `SignedFileController` вызывает `systemAuthenticator.withSystem(...)` только после проверки HMAC и `exp`.
  - **Остаточные риски и меры:**
    1. **Утечка query-строки:** `?exp=...&sig=...` может попасть в access-логи прокси и историю скачиваний браузера. **Смягчено (#238):** контейнер `web` в compose пишет `/files/` в формате `noquery` (только `$uri`). `Referrer-Policy: no-referrer` задан на SPA (F5) и на `/files/**` (ядро). На внешнем TLS-терминаторе стоит повторить тот же подход к access-логам.
    2. **TTL:** `15m` оправданы для картинок статей (`MediaImageView` уже перезапрашивает ссылки по `onError`). Для одноразовых экспортов (`POST /versions/{id}/exports`) достаточно более короткого TTL (2-5 минут).
    3. **Задержка отзыва доступа:** исключённый из редакции пользователь сможет скачать уже выданную ссылку до `exp` (до 15 мин). Для MVP с коротким TTL приемлемо.
    4. **Ротация ключа:** поддерживается один `signingSecret`, поэтому смена ключа сразу инвалидирует активные ссылки (для MVP/пилота приемлемо; поддержку двух ключей можно добавить позже).

### F8 [Low]: сроки жизни токенов и сессии Authorization Server
- **Где:** `backend/src/main/resources/application.properties:67-69`.
- **Текущие значения:**
  - `access-token-time-to-live`: `15m` — хорошо (reference-токен, отзывается мгновенно).
  - `authorization-code-time-to-live`: `5m` — допустимо (для same-origin SPA можно сжать до `1m`-`2m`).
  - `refresh-token-time-to-live`: `7d` — допустимо при ротации и reuse detection, но с учётом хранения только в памяти JS токен на `7d` живёт лишь пока открыта вкладка без перезагрузки.
  - `server.servlet.session.timeout`: **не задан** (действует дефолт Spring Boot `30m`). Поскольку перезагрузка страницы сбрасывает токены из памяти и использует cookie `JSESSIONID` для входа без пароля, редактор после 30 минут работы в SPA (на тихих refresh-ах) при нажатии F5 неожиданно попадёт на `/as-login`.
- **Рекомендация:** явно задать `server.servlet.session.timeout` (например, `8h` или `12h` на рабочий день) вместе с `Secure`/`HttpOnly`/`SameSite=Lax` и решить, оставить ли `refresh-token-time-to-live` равным `7d` или приблизить к `24h`.

### F9 [Low]: лишние `permitAll`-пути в `EditorialLabSecurityConfiguration`
- **Где:** `backend/src/main/java/com/digitilius/editoriallab/security/EditorialLabSecurityConfiguration.java:35-44`.
- **Проблема:** `publicFilterChain` безусловно открывает `/public/**` (остаток шаблона Jmix) и `/v3/api-docs/**`. Сейчас `springdoc` подключён только в `testImplementation` и выключен в `application.properties:82`, так что в продакшене `/v3/api-docs` не работает, но удаление `/public/**` и ограничение `/v3/api-docs/**` профилем `test` исключит случайную публикацию в будущем.

### F10 [Low]: мелкие краевые случаи в SPA
- **Где:** `frontend/src/auth/oauth.ts:77-78, 105-107`, `frontend/src/auth/CallbackPage.tsx:41, 54`.
- **Проблема:**
  - `storeTokenResponse` подставляет `previousRefreshToken`, если сервер не прислал `response.refresh_token`. При `reuse-refresh-tokens=false` повторная отправка старого токена вызовет reuse detection и убьёт сессию; безопаснее `response.refresh_token ?? null`.
  - `safeReturnPath` отсекает `//`, но стоит также отсекать `/\` (`!path.startsWith("/\\")`) от особенностей нормализации URL браузерами.
  - `CallbackPage` выводит сырое значение query-параметра `error` в `<Alert>`. React экранирует HTML (XSS нет), но маппинг известных кодов OAuth на русские сообщения защитит от подмены текста в поддельных callback-ссылках.

## Архитектурное решение: refresh-токены с ротацией vs BFF

| Критерий | Текущий вариант: PKCE + токены в памяти + ротация refresh-токенов | Альтернатива: Backend-for-Frontend (BFF) |
| --- | --- | --- |
| Риск при XSS | JS может прочитать текущие токены, пока открыта вкладка; reuse detection отзывает сессию при ротации любой стороной (после фикса F2) | Токены не попадают в JS браузера; XSS всё равно может слать same-origin запросы в активной сессии, но не может украсть токен для работы с другого устройства |
| Переживание перезагрузки | Токены нигде не сохраняются; используется `JSESSIONID` Authorization Server | Обрабатывается `HttpOnly`-cookie сессии BFF |
| Поверхность CSRF | Нет на `/api/**` (заголовок `Authorization: Bearer`) | Требуется защита от CSRF на всех изменяющих запросах `/api/**` (аутентификация по cookie) |
| Сложность и эксплуатация | Уже реализовано, протестировано, один origin за nginx, без лишних сервисов | Нужен stateful/cookie слой BFF (например, Spring Cloud Gateway или отдельный сервис) + CSRF + cookie-авторизация для SSE |

### Рекомендация
**Оставить текущий вариант (PKCE + токены в памяти + ротация refresh-токенов) для MVP и первого релиза.** Это подтверждает решения от 2026-12-13 и 2026-12-14. До релиза закрыть F2, F4 и F5; F3 — до любого нелокального запуска. F1 отложен.

Причины:
1. SPA и ядро уже работают на одном origin за nginx без CORS и без сохранения токенов в `localStorage`/`sessionStorage`.
2. React + Mantine + строгая схема TipTap (`api/document.schema.json`), отсутствие `dangerouslySetInnerHTML`, запрет SVG при загрузке и строгий CSP на SPA (F5) держат поверхность XSS минимальной.
3. Внедрение BFF сейчас добавит CSRF-обвязку, ещё один stateful-компонент и переделку авторизации SSE, отвлекая от главных задач до релиза (Треки 3-5).
4. К BFF имеет смысл вернуться позже, только если в SPA появятся сторонние плагины / недоверенный HTML, мультидоменная схема или формальные требования заказчиков на полное отсутствие токенов в памяти браузера.

## Что нужно для закрытия #35

1. Решение **refresh-токены вместо BFF** подтверждено 2026-12-18 и записано в `docs/README.md`.
2. Статусы находок согласованы 2026-12-18 (см. реестр). Предрелизные issues пока не заводятся.
3. После мержа этого PR можно закрыть `#35`, если Станислав согласен.
