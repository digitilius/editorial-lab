// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { authConfig, redirectUri } from "./config";
import { savePendingLogin, takePendingLogin } from "./pendingLogin";
import { createCodeChallenge, createCodeVerifier, createState } from "./pkce";
import { clearTokens, getTokens, isAccessTokenExpiring, setTokens } from "./tokenStore";

export class AuthError extends Error {
  readonly code: string;

  constructor(code: string) {
    super(code);
    this.name = "AuthError";
    this.code = code;
  }
}

type RedirectFn = (url: string) => void;

let redirectImpl: RedirectFn = (url) => {
  window.location.assign(url);
};

export function redirectTo(url: string): void {
  redirectImpl(url);
}

export function setRedirectImpl(fn: RedirectFn): void {
  redirectImpl = fn;
}

export function resetRedirectImpl(): void {
  redirectImpl = (url) => {
    window.location.assign(url);
  };
}

interface TokenResponse {
  access_token?: string;
  refresh_token?: string;
  expires_in?: number;
  token_type?: string;
  scope?: string;
  error?: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

async function postForm(path: string, body: URLSearchParams): Promise<TokenResponse> {
  const response = await fetch(path, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body,
  });
  let payload: unknown = undefined;
  try {
    payload = await response.json();
  } catch {
    payload = undefined;
  }
  if (!response.ok) {
    const code = isRecord(payload) && typeof payload.error === "string"
      ? payload.error
      : `http_${response.status}`;
    throw new AuthError(code);
  }
  return (isRecord(payload) ? payload : {}) as TokenResponse;
}

function storeTokenResponse(response: TokenResponse, previousRefreshToken: string | null): void {
  if (typeof response.access_token !== "string" || typeof response.expires_in !== "number") {
    throw new AuthError("invalid_token_response");
  }
  const refreshToken =
    typeof response.refresh_token === "string" ? response.refresh_token : previousRefreshToken;
  setTokens({
    accessToken: response.access_token,
    refreshToken,
    expiresAt: Date.now() + response.expires_in * 1000,
  });
}

export async function startLogin(returnTo: string): Promise<void> {
  const state = createState();
  const codeVerifier = createCodeVerifier();
  const codeChallenge = await createCodeChallenge(codeVerifier);
  savePendingLogin({ state, codeVerifier, returnTo });

  const params = new URLSearchParams({
    response_type: "code",
    client_id: authConfig.clientId,
    redirect_uri: redirectUri(),
    scope: authConfig.scope,
    state,
    code_challenge: codeChallenge,
    code_challenge_method: "S256",
  });
  redirectTo(`${authConfig.authorizePath}?${params.toString()}`);
}

/** Only same-origin paths are accepted as a post-login target. */
function safeReturnPath(path: string): string {
  return path.startsWith("/") && !path.startsWith("//") ? path : "/";
}

export async function completeLogin(search: string): Promise<string> {
  const params = new URLSearchParams(search);
  const error = params.get("error");
  if (error) {
    throw new AuthError(error);
  }
  const code = params.get("code");
  const state = params.get("state");
  if (!code || !state) {
    throw new AuthError("missing_callback_params");
  }
  const pending = takePendingLogin();
  if (!pending || pending.state !== state) {
    throw new AuthError("state_mismatch");
  }

  const response = await postForm(
    authConfig.tokenPath,
    new URLSearchParams({
      grant_type: "authorization_code",
      client_id: authConfig.clientId,
      code,
      redirect_uri: redirectUri(),
      code_verifier: pending.codeVerifier,
    }),
  );
  storeTokenResponse(response, null);
  return safeReturnPath(pending.returnTo);
}

let refreshInFlight: Promise<void> | null = null;

export async function refreshTokens(): Promise<void> {
  if (refreshInFlight) {
    return refreshInFlight;
  }
  refreshInFlight = (async () => {
    const current = getTokens();
    const refreshToken = current?.refreshToken;
    if (!refreshToken) {
      throw new AuthError("no_session");
    }
    try {
      const response = await postForm(
        authConfig.tokenPath,
        new URLSearchParams({
          grant_type: "refresh_token",
          client_id: authConfig.clientId,
          refresh_token: refreshToken,
        }),
      );
      storeTokenResponse(response, refreshToken);
    } catch (error) {
      clearTokens();
      throw error;
    }
  })().finally(() => {
    refreshInFlight = null;
  });
  return refreshInFlight;
}

export async function getValidAccessToken(): Promise<string | null> {
  const current = getTokens();
  if (!current) {
    return null;
  }
  if (isAccessTokenExpiring() && current.refreshToken) {
    try {
      await refreshTokens();
    } catch {
      return null;
    }
    return getTokens()?.accessToken ?? null;
  }
  return current.accessToken;
}

/**
 * Called after a 401. Returns the access token to replay the request with, or null when the
 * session is lost. When another request has already refreshed the tokens, they are reused: rotating
 * again would be wasteful and every refresh token must be presented at most once.
 */
export async function recoverAccessToken(failedAuthorization: string | null): Promise<string | null> {
  const current = getTokens();
  if (current && failedAuthorization && failedAuthorization !== `Bearer ${current.accessToken}`) {
    return current.accessToken;
  }
  try {
    await refreshTokens();
    return getTokens()?.accessToken ?? null;
  } catch {
    return null;
  }
}

async function revokeToken(token: string, tokenTypeHint: "refresh_token" | "access_token"): Promise<void> {
  try {
    await fetch(authConfig.revokePath, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        token,
        token_type_hint: tokenTypeHint,
        client_id: authConfig.clientId,
      }),
    });
  } catch {
    // Best-effort revocation: local logout must still complete.
  }
}

export async function logout(): Promise<void> {
  const current = getTokens();
  try {
    if (current?.refreshToken) {
      await revokeToken(current.refreshToken, "refresh_token");
    }
    if (current?.accessToken) {
      await revokeToken(current.accessToken, "access_token");
    }
  } finally {
    clearTokens();
  }
}
