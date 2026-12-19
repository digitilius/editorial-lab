# Pre-release security review: SPA OAuth2 tokens and signed file URLs (#35)

[Русская версия](security-review-spa-tokens.ru.md)

Security review for [#35](https://github.com/digitilius/editorial-lab/issues/35), audited against `main` (`9baa909`, 2026-12-17). Covers the public SPA OAuth2 PKCE flow, custom Jmix Authorization Server extensions, refresh token rotation and reuse detection, token/session lifetimes, same-origin proxying (CORS), logout, signed `/files/**` URLs (from #82), and the decision between rotating refresh tokens and a BFF.

Status: **finding dispositions agreed by Stanislav on 2026-12-18**. Keep PKCE, in-memory tokens and rotating refresh tokens, without a BFF. Fix F2, F3, F4 and F5 before release. F1 is deferred. This PR does not open pre-release issues.

## Executive verdict

The core design (Authorization Code + PKCE S256, opaque reference tokens, in-memory-only SPA storage, rotating refresh tokens with SHA-256 reuse detection, same-origin proxy without backend CORS, HMAC-SHA256 signed `/files/**` URLs with strict headers) is sound for an MVP / first release. Agreed dispositions: fix F2, F4 and F5 before release, fix F3 before any non-local deployment; F1 is deferred.

1. **F1 (High):** Logout revokes tokens but leaves the Authorization Server HTTP session (`JSESSIONID`) active, allowing silent re-login without a password.
2. **F2 (High):** `RefreshTokenReuseDetectingAuthorizationService.save()` is non-atomic; concurrent refresh requests with the same token can race past reuse detection or hit a duplicate-key 500 on `EDITLAB_ROTATED_REFRESH_TOKEN`.
3. **F3 (High):** Default `application.properties` ships dev credentials (`ui.login.defaultUsername`/`defaultPassword=admin`) and fails open when `EDITORIAL_FILES_SIGNING_SECRET` is empty (ephemeral random key).
4. **F4 (High):** Neither `deploy/nginx.conf` nor `frontend/vite.config.ts` proxies `/files/`, so same-origin signed file URLs fall through to `index.html`; `server.forward-headers-strategy` is unset, breaking HTTPS scheme detection and `Secure` cookies behind a TLS proxy.
5. **F5 (Medium):** `deploy/nginx.conf` sets no browser security headers (`Content-Security-Policy`, `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors`), leaving in-memory tokens with no CSP defence against XSS.

## What is already verified as sound

- **PKCE S256 and state validation:** `require-proof-key=true` (`application.properties:64`); missing or wrong `code_verifier` is rejected with `invalid_grant` (`PublicClientGrantAuthenticationConverter.java:61-67`, verified in `AuthorizationServerPkceTest`). The SPA generates 256-bit `code_verifier` and 128-bit `state` via `crypto.getRandomValues` (`frontend/src/auth/pkce.ts:12-29`), stores pending login state in `sessionStorage` only until the callback consumes and deletes it (`pendingLogin.ts:28-33`), checks `state` (`oauth.ts:120-123`), and validates post-login return paths (`safeReturnPath`, `oauth.ts:105-107`).
- **In-memory-only token storage:** `frontend/src/auth/tokenStore.ts` keeps `accessToken`, `refreshToken`, and `expiresAt` strictly in module memory. No token is written to `localStorage` or `sessionStorage` (checked across `frontend/src/` and covered by `oauth.test.ts:188-197`). No `dangerouslySetInnerHTML` or `innerHTML` exists in `frontend/src/`.
- **Opaque reference tokens:** `access-token-format=reference` (`application.properties:66`), stored in Jmix's DB-backed `OAuth2AuthorizationService` (`io/jmix/authserver/liquibase/changelog.xml`). Revocation takes effect immediately on API calls; SSE streams read token expiry from the authorization store (`AccessTokenSupport.java:34-41`).
- **Refresh token entropy and single-flight client refresh:** `PublicClientRefreshTokenGenerator.java:28-29` generates 96 random bytes (768 bits) base64url-encoded; `reuse-refresh-tokens=false` (`application.properties:70`). On the SPA side, `refreshInFlight` (`oauth.ts:139-169`) and `recoverAccessToken` (`oauth.ts:192-203`) coalesce concurrent refreshes and 401 recoveries within a tab.
- **Same-origin architecture (no CORS):** Vite (`frontend/vite.config.ts`) and compose nginx (`deploy/nginx.conf`) proxy API and Authorization Server endpoints on the SPA origin; backend CORS is disabled.
- **Signed file URL cryptography and content validation:** `SignedUrlService.java` computes HMAC-SHA256 over `kind\nid\nexp`, validates in constant time (`MessageDigest.isEqual`), and requires at least 32 characters when configured. `SignedFileController.java:90-96` sends `X-Content-Type-Options: nosniff`, `Content-Security-Policy: default-src 'none'; sandbox`, `Referrer-Policy: no-referrer`, and `Cache-Control: private`. `MediaService.java:51-52` restricts uploads via magic bytes to `png`, `jpeg`, `gif`, and `webp` (no SVG/HTML).

## Findings register

Agreed dispositions use the `#35` statuses: **Must fix before release**, **Accepted**, or **Deferred**.

| ID | Severity | Area | Finding | Disposition |
| --- | --- | --- | --- | --- |
| F1 | High | Logout | Logout revokes tokens but leaves the Authorization Server `JSESSIONID` session active | Deferred (decision of 2026-12-14: ending the AS session is outside this slice) |
| F2 | High | Reuse detection | Concurrent refresh race in `RefreshTokenReuseDetectingAuthorizationService.save()` + unindexed expiry cleanup | Must fix before release |
| F3 | High | Release config | Fail-open `EDITORIAL_FILES_SIGNING_SECRET`, pre-filled `admin/admin` in default `application.properties`, dev redirect URIs | Must fix before any non-local deployment |
| F4 | High | Proxy / TLS | Missing `/files/` proxy in `nginx.conf` and `vite.config.ts`; missing `server.forward-headers-strategy` and `Secure` cookie config | Must fix before release |
| F5 | Medium | XSS defence | No CSP or browser security headers on the SPA in `deploy/nginx.conf` | Must fix before release |
| F6 | Medium | Public client / rate limits | Minor hardening in custom OAuth2 converter/provider/generator; missing confidential-client bypass test; no proxy rate limits on `/as-login` and `/oauth2/*` | Defer converter nits; the regression test may be added; rate limit before a public internet launch |
| F7 | Medium | Signed `/files/**` | Bearer-less links stay valid until `exp`; query `sig` in access logs (mitigated #238); 15m TTL for one-shot exports | Accepted design; `Referrer-Policy: no-referrer` (F5 + core) and path-only nginx access logs for `/files/` (#238); export TTL unchanged |
| F8 | Low | Lifetimes | `7d` in-memory refresh token vs unset `server.servlet.session.timeout` (30m default) causes mismatched reload UX | Set the session timeout before release; do not shorten the `7d` refresh lifetime |
| F9 | Low | Filter chain | `EditorialLabSecurityConfiguration` permits `/public/**` and `/v3/api-docs/**` unconditionally | Deferred (clean up before release) |
| F10 | Low | SPA edge cases | `storeTokenResponse` fallback to `previousRefreshToken`; raw `error` query param in `CallbackPage`; backslash check in `safeReturnPath` | Deferred (small hardening PR) |

## Detailed findings

### F1 [High]: Logout does not end the Authorization Server session
- **Where:** `frontend/src/auth/AuthProvider.tsx:47-53`, `frontend/src/auth/oauth.ts:221-233`, `deploy/nginx.conf`, `backend/src/main/resources/application.properties:62`.
- **Issue:** `oauth.logout()` revokes `refresh_token` and `access_token` at `/oauth2/revoke` and clears in-memory state, then navigates to `/signed-out`. The Jmix Authorization Server HTTP session (`JSESSIONID`) remains valid. Clicking "Войти снова" or opening `/` immediately re-authenticates via `/oauth2/authorize` with no password prompt (and blocks switching accounts without clearing browser cookies). Note that `post-logout-redirect-uris` is already configured in `application.properties:62`, but nothing calls an AS logout endpoint and `nginx.conf` does not proxy one.
- **Pre-release fix:** Add server-side AS session termination (either OIDC RP-initiated logout `/connect/logout` with `openid` scope and `id_token_hint`, or a dedicated CSRF-safe logout endpoint proxied through nginx that invalidates `JSESSIONID` and clears the cookie before redirecting to `/signed-out`).

### F2 [High]: Race condition in refresh token reuse detection
- **Where:** `backend/src/main/java/com/digitilius/editoriallab/security/oauth2/RefreshTokenReuseDetectingAuthorizationService.java:46-55, 82-90`, `backend/src/main/resources/com/digitilius/editoriallab/liquibase/changelog/090-create-rotated-refresh-token.xml:12-26`.
- **Issue:** `save()` executes `delegate.findById(id)` -> `delegate.save(authorization)` -> `INSERT INTO EDITLAB_ROTATED_REFRESH_TOKEN` without a transaction or row lock. If an attacker and the legitimate client (or two network retries) present the same refresh token concurrently, both can pass `delegate.findByToken()` before either persists the rotation. Both issue new access/refresh tokens; the second `save()` either misses the reuse condition or fails with a primary-key conflict on `TOKEN_HASH` (`500 Internal Server Error`) instead of revoking the authorization. In addition, line 87 runs `DELETE FROM EDITLAB_ROTATED_REFRESH_TOKEN WHERE EXPIRES_AT < ?` on every refresh without an index on `EXPIRES_AT`.
- **Pre-release fix:** Serialize rotation per authorization (e.g., lock the authorization row with `SELECT ... FOR UPDATE` or optimistic version check inside a `@Transactional` boundary, use idempotent insert / conflict-triggered revocation), add an index on `EXPIRES_AT` (or move cleanup to a scheduled job), and add a concurrent-refresh test to `AuthorizationServerPkceTest`.

### F3 [High]: Fail-open signing secret and development defaults in base config
- **Where:** `backend/src/main/java/com/digitilius/editoriallab/files/SignedUrlService.java:107-114`, `backend/src/main/resources/application.properties:16-17, 61-62, 87, 110`, `deploy/compose.yaml:55-63`.
- **Issue:**
  1. When `EDITORIAL_FILES_SIGNING_SECRET` is empty, `SignedUrlService` logs a warning and generates an ephemeral random key, silently breaking links across restarts and multiple replicas.
  2. `ui.login.defaultUsername=admin` and `ui.login.defaultPassword=admin` live in the base `application.properties` bundled into the production JAR, and `editorial.seed.enabled=true` is on by default.
  3. Default `EDITORIAL_SPA_REDIRECT_URIS` points to HTTP `localhost:5173`, and `deploy/compose.yaml` hardcodes `http://localhost:5173/oauth2/callback` alongside the compose origin.
- **Pre-release fix:** Split local defaults into `application-dev.properties` (or add a `prod` profile) that fails startup if `EDITORIAL_FILES_SIGNING_SECRET` is unset, disables pre-filled login credentials and demo seeding, and requires explicit HTTPS `EDITORIAL_SPA_REDIRECT_URIS` and `EDITORIAL_FILES_PUBLIC_BASE_URL`.

### F4 [High]: Missing `/files/` proxy route and missing forwarded-header / `Secure` cookie config
- **Where:** `deploy/nginx.conf`, `frontend/vite.config.ts`, `backend/src/main/java/com/digitilius/editoriallab/files/SignedUrlService.java:91-101`, `backend/src/main/resources/application.properties`.
- **Issue:**
  1. Both `deploy/nginx.conf` and `frontend/vite.config.ts` proxy `/api/`, `/oauth2/`, `/.well-known/`, and `/as-login` (`/aslogin/`), but **neither proxies `/files/`**. When `EDITORIAL_FILES_PUBLIC_BASE_URL` is unset, `SignedUrlService` derives the URL from the forwarded `Host` header (e.g., `http://localhost:3000/files/media/...`), which hits nginx's `location /` fallback and returns `index.html`.
  2. `application.properties` does not set `server.forward-headers-strategy` (`framework` or `native`), so behind a TLS-terminating reverse proxy Spring ignores `X-Forwarded-Proto: https`. That causes `http://` issuer/redirect URLs, `http://` signed file URLs, and non-`Secure` `JSESSIONID` cookies.
- **Pre-release fix:** Proxy `/files/` in `deploy/nginx.conf` and `frontend/vite.config.ts`; configure `server.forward-headers-strategy` for trusted proxies and enforce `server.servlet.session.cookie.secure=true`, `http-only=true`, `same-site=lax` in production.

### F5 [Medium]: No CSP or browser security headers on the SPA
- **Where:** `deploy/nginx.conf:13-72`, `frontend/index.html`.
- **Issue:** Because the SPA keeps `access_token` and `refresh_token` in JS memory, XSS is the primary threat vector. `SignedFileController` sets strict headers on `/files/**`, but `nginx.conf` sends none on the SPA HTML/assets.
- **Pre-release fix:** Add response headers in `nginx.conf`:
  - `Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'self'` (tighten `style-src` if Mantine supports nonces/hashes without `'unsafe-inline'`).
  - `X-Content-Type-Options: nosniff`
  - `Referrer-Policy: no-referrer`
  - `Strict-Transport-Security` at the HTTPS reverse proxy.

### F6 [Medium]: Custom public-client auth hardening, missing regression test, and endpoint rate limits
- **Where:** `PublicClientGrantAuthenticationConverter.java:56-73`, `PublicClientGrantAuthenticationProvider.java:39-70`, `PublicClientRefreshTokenGenerator.java:34-42`, `AuthorizationServerPkceTest.java`.
- **Issue:**
  - `PublicClientGrantAuthenticationConverter` restricts revocation to exact `/oauth2/revoke`, while `grant_type=refresh_token` matches any POST URI on the AS chain (harmless today since only `/oauth2/token` accepts it, but restricting to `/oauth2/token` is cleaner).
  - `PublicClientGrantAuthenticationProvider` exposes which check failed (`client_id` vs `authentication_method` vs `grant_type`) in error descriptions; use a generic `invalid_client` description.
  - `PublicClientRefreshTokenGenerator.generate()` does not explicitly check `context.getRegisteredClient().getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN)` (relies on Spring Authorization Server not calling it otherwise).
  - `AuthorizationServerPkceTest` does not explicitly assert that a confidential client (`client_secret_basic` / `client_secret_post`) cannot authenticate with `client_id` alone on `/oauth2/token` or `/oauth2/revoke` (line 49 of the provider blocks it today, but it should be locked in by a test).
  - `/as-login`, `/oauth2/token`, and `/oauth2/revoke` have no rate limiting (should be enforced at the reverse proxy before public deployment).

### F7 [Medium]: Signed `/files/**` URLs trade-offs (issue #82 prerequisite)
- **Where:** `SignedUrlService.java`, `SignedFileController.java`, `FilesProperties.java`, `MediaApiService.java`, `ExportApiService.java`, `frontend/src/editor/mediaImageView.tsx`.
- **Assessment:**
  - **Accepted design:** Bearer-less HMAC-signed URLs are necessary for `<img>` and native browser downloads and match the planned S3 presigned URL architecture (`docs/architecture/file-storage.md`). Office isolation is enforced at URL issuance time by secured `DataManager` queries in `MediaService` / `ExportService`; `SignedFileController` uses `systemAuthenticator.withSystem(...)` only after HMAC and expiry pass.
  - **Residual risks and mitigations:**
    1. **Query-string leakage:** `?exp=...&sig=...` can appear in proxy access logs and browser download history. **Mitigated (#238):** the compose `web` container logs `/files/` with a `noquery` format (`$uri` only). `Referrer-Policy: no-referrer` is set on the SPA (F5) and on `/files/**` (core). External TLS terminators should apply the same access-log pattern.
    2. **TTL:** `15m` is appropriate for article images (`MediaImageView` already refetches signed URLs on `onError`). For one-shot export downloads (`POST /versions/{id}/exports`), a shorter TTL (2-5 minutes) reduces exposure if a link is shared or left in history.
    3. **Revocation delay:** A user removed from an office can still fetch an already-issued URL until `exp` (up to 15m). Acceptable for MVP with short TTL.
    4. **Secret rotation:** Only one `signingSecret` is supported; rotating it immediately invalidates active links (acceptable for MVP/pilot; dual-key support can wait until zero-downtime key rotation is needed).

### F8 [Low]: Token and Authorization Server session lifetimes
- **Where:** `backend/src/main/resources/application.properties:67-69`.
- **Current values:**
  - `access-token-time-to-live`: `15m` - good (opaque reference token, revocable immediately).
  - `authorization-code-time-to-live`: `5m` - acceptable (can be tightened to `1m`-`2m` for same-origin SPA).
  - `refresh-token-time-to-live`: `7d` - acceptable with rotation + reuse detection, but note that because tokens stay in JS memory only, a `7d` refresh token only outlives an idle open tab.
  - `server.servlet.session.timeout`: **unset** (falls back to Spring Boot's default `30m`). Because a page reload clears in-memory tokens and relies on the AS `JSESSIONID` cookie for passwordless re-entry, an editor who reloads after 30 minutes of working in the SPA (while refreshing tokens silently) will unexpectedly hit `/as-login`.
- **Recommendation:** Set `server.servlet.session.timeout` explicitly (for example, `8h` or `12h` for an editorial workday) alongside `Secure`/`HttpOnly`/`SameSite=Lax`, and decide whether `refresh-token-time-to-live` should stay `7d` or align closer to `24h`.

### F9 [Low]: Unused `permitAll` matchers in `EditorialLabSecurityConfiguration`
- **Where:** `backend/src/main/java/com/digitilius/editoriallab/security/EditorialLabSecurityConfiguration.java:35-44`.
- **Issue:** `publicFilterChain` permits `/public/**` (unused Jmix template path) and `/v3/api-docs/**` unconditionally. Today `springdoc` is `testImplementation`-only and disabled in `application.properties:82`, so `/v3/api-docs` is not live in production, but removing `/public/**` and restricting `/v3/api-docs/**` to the `test` profile prevents accidental exposure later.

### F10 [Low]: Minor SPA auth hardening
- **Where:** `frontend/src/auth/oauth.ts:77-78, 105-107`, `frontend/src/auth/CallbackPage.tsx:41, 54`.
- **Issue:**
  - `storeTokenResponse` falls back to `previousRefreshToken` if `response.refresh_token` is omitted. With `reuse-refresh-tokens=false`, reusing the old refresh token would trigger reuse detection and kill the session; prefer `response.refresh_token ?? null`.
  - `safeReturnPath` rejects `//` but should also reject `/\` (`!path.startsWith("/\\")`) against browser URL normalization quirks.
  - `CallbackPage` renders raw `error` query parameter text in `<Alert>`. React escapes HTML (no XSS), but mapping known OAuth error codes to Russian messages prevents misleading spoofed text in crafted callback links.

## Architectural decision: rotating refresh tokens vs. BFF

| Criterion | Current: PKCE + in-memory tokens + rotating refresh tokens | Alternative: Backend-for-Frontend (BFF) |
| --- | --- | --- |
| Token exposure on XSS | JS can read current access/refresh token while tab is open; reuse detection revokes session once either side rotates (after F2 fix) | Tokens never enter browser JS; XSS can still issue same-origin API calls during the active session, but cannot exfiltrate tokens off-device |
| Persistence across reload | None in storage; relies on AS `JSESSIONID` cookie | Handled by BFF `HttpOnly` session cookie |
| CSRF surface | None on `/api/**` (Bearer header) | Required on every mutating `/api/**` request (cookie-authenticated) |
| Architecture & ops cost | Already built, tested, same-origin behind nginx; zero extra components | Requires a stateful/cookie BFF layer (e.g. Spring Cloud Gateway or separate BFF service) + CSRF + SSE cookie auth |

### Recommendation
**Keep PKCE + in-memory tokens + rotating refresh tokens for MVP / first release.** This confirms the decisions of 2026-12-13 and 2026-12-14. Fix F2, F4 and F5 before release; fix F3 before any non-local deployment. F1 is deferred.

Reasons:
1. The SPA and core already run on a single origin behind nginx with no CORS and no persistent browser token storage.
2. React + Mantine + strict TipTap document schema (`api/document.schema.json`), no `dangerouslySetInnerHTML`, no SVG uploads, plus a strict SPA CSP (F5) keep the XSS surface small.
3. Introducing a BFF now adds CSRF complexity, another stateful boundary, and SSE auth changes without blocking the real pre-release priorities (Tracks 3-5).
4. Revisit BFF later only if the SPA adds untrusted third-party plugins/HTML widgets, requires multi-domain APIs, or faces enterprise compliance mandates forbidding browser-memory tokens.

## Next steps to close #35

1. The **refresh tokens instead of a BFF** decision was confirmed on 2026-12-18 and recorded in `docs/README.md`.
2. Finding dispositions were agreed on 2026-12-18 (see the registry). Pre-release issues are not opened yet.
3. After this PR is merged, `#35` can be closed if Stanislav agrees.
