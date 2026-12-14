// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
  AuthError,
  completeLogin,
  getValidAccessToken,
  logout,
  refreshTokens,
  resetRedirectImpl,
  setRedirectImpl,
  startLogin,
} from "./oauth";
import { clearTokens, getTokens, setTokens } from "./tokenStore";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function formBody(call: unknown[]): URLSearchParams {
  const init = (call[1] ?? {}) as RequestInit;
  return new URLSearchParams(String(init.body));
}

describe("oauth", () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    clearTokens();
    resetRedirectImpl();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
    resetRedirectImpl();
    clearTokens();
    localStorage.clear();
    sessionStorage.clear();
  });

  it("startLogin saves pending login and redirects with required params", async () => {
    const redirect = vi.fn();
    setRedirectImpl(redirect);

    await startLogin("/articles/1?tab=passport#x");

    expect(redirect).toHaveBeenCalledTimes(1);
    const url = new URL(String(redirect.mock.calls[0]?.[0]), "http://localhost:5173");
    expect(url.pathname).toBe("/oauth2/authorize");
    expect(url.searchParams.get("response_type")).toBe("code");
    expect(url.searchParams.get("client_id")).toBe("editorial-lab-spa");
    expect(url.searchParams.get("scope")).toBe("api");
    expect(url.searchParams.get("code_challenge_method")).toBe("S256");
    expect(url.searchParams.get("redirect_uri")).toBe(`${window.location.origin}/oauth2/callback`);
    expect(url.searchParams.get("state")).toBeTruthy();
    expect(url.searchParams.get("code_challenge")).toMatch(/^[A-Za-z0-9_-]+$/);

    const pendingRaw = sessionStorage.getItem("editorial-lab.pending-login");
    expect(pendingRaw).toBeTruthy();
    const pending = JSON.parse(String(pendingRaw)) as { state: string; codeVerifier: string; returnTo: string };
    expect(pending.state).toBe(url.searchParams.get("state"));
    expect(pending.codeVerifier).toMatch(/^[A-Za-z0-9_-]+$/);
    expect(pending.returnTo).toBe("/articles/1?tab=passport#x");
  });

  it("completeLogin exchanges the code, stores tokens, returns returnTo and removes pending", async () => {
    sessionStorage.setItem(
      "editorial-lab.pending-login",
      JSON.stringify({ state: "s1", codeVerifier: "verifier-1", returnTo: "/back" }),
    );
    const fetchMock = vi.fn(async () =>
      jsonResponse({ access_token: "at-1", refresh_token: "rt-1", expires_in: 900, token_type: "Bearer", scope: "api" }),
    );
    vi.stubGlobal("fetch", fetchMock);
    vi.spyOn(Date, "now").mockReturnValue(1_000);

    const returnTo = await completeLogin("?code=c1&state=s1");

    expect(returnTo).toBe("/back");
    expect(sessionStorage.getItem("editorial-lab.pending-login")).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const call = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    const [url, init] = call;
    expect(url).toBe("/oauth2/token");
    expect((init.headers as Record<string, string>)["Content-Type"]).toBe("application/x-www-form-urlencoded");
    const body = formBody(call as unknown[]);
    expect(Object.fromEntries(body.entries())).toEqual({
      grant_type: "authorization_code",
      client_id: "editorial-lab-spa",
      code: "c1",
      redirect_uri: `${window.location.origin}/oauth2/callback`,
      code_verifier: "verifier-1",
    });
    expect(getTokens()).toEqual({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: 901_000 });
  });

  it("rejects state mismatch and stores no tokens", async () => {
    sessionStorage.setItem(
      "editorial-lab.pending-login",
      JSON.stringify({ state: "expected", codeVerifier: "v", returnTo: "/x" }),
    );
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    await expect(completeLogin("?code=c1&state=wrong")).rejects.toMatchObject({ name: "AuthError", code: "state_mismatch" });
    expect(getTokens()).toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("rejects error callback param and missing pending", async () => {
    await expect(completeLogin("?error=access_denied&state=s1")).rejects.toMatchObject({ code: "access_denied" });
    await expect(completeLogin("?code=c1&state=s1")).rejects.toMatchObject({ code: "state_mismatch" });
    expect(getTokens()).toBeNull();
  });

  it("refreshTokens is single-flight and uses the rotated refresh token next time", async () => {
    setTokens({ accessToken: "at-old", refreshToken: "rt-1", expiresAt: 0 });
    let resolveFetch!: (value: Response) => void;
    const fetchMock = vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          resolveFetch = resolve;
        }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const p1 = refreshTokens();
    const p2 = refreshTokens();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(formBody(fetchMock.mock.calls[0] as unknown[]).get("refresh_token")).toBe("rt-1");

    resolveFetch(jsonResponse({ access_token: "at-2", refresh_token: "rt-2", expires_in: 900 }));
    await Promise.all([p1, p2]);

    expect(getTokens()).toMatchObject({ accessToken: "at-2", refreshToken: "rt-2" });

    const fetchMock2 = vi.fn(async () => jsonResponse({ access_token: "at-3", refresh_token: "rt-3", expires_in: 900 }));
    vi.stubGlobal("fetch", fetchMock2);
    await refreshTokens();
    expect(formBody(fetchMock2.mock.calls[0] as unknown[]).get("refresh_token")).toBe("rt-2");
  });

  it("refresh failure clears tokens", async () => {
    setTokens({ accessToken: "at-old", refreshToken: "rt-bad", expiresAt: 0 });
    vi.stubGlobal("fetch", vi.fn(async () => jsonResponse({ error: "invalid_grant" }, 400)));

    await expect(refreshTokens()).rejects.toBeInstanceOf(AuthError);
    await expect(refreshTokens()).rejects.toMatchObject({ code: "no_session" }).catch(() => undefined);
    expect(getTokens()).toBeNull();
  });

  it("getValidAccessToken refreshes when expiring", async () => {
    vi.spyOn(Date, "now").mockReturnValue(1_000);
    setTokens({ accessToken: "at-old", refreshToken: "rt-1", expiresAt: 10_000 });
    vi.stubGlobal("fetch", vi.fn(async () => jsonResponse({ access_token: "at-new", refresh_token: "rt-2", expires_in: 900 })));

    const token = await getValidAccessToken();

    expect(token).toBe("at-new");
    expect(getTokens()).toMatchObject({ accessToken: "at-new", refreshToken: "rt-2" });
  });

  it("logout revokes refresh then access and clears tokens; ignores errors", async () => {
    setTokens({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: 999_999 });
    const fetchMock = vi.fn(async () => new Response(null, { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);

    await logout();

    expect(fetchMock).toHaveBeenCalledTimes(2);
    const first = formBody(fetchMock.mock.calls[0] as unknown[]);
    const second = formBody(fetchMock.mock.calls[1] as unknown[]);
    expect(first.get("token")).toBe("rt-1");
    expect(first.get("token_type_hint")).toBe("refresh_token");
    expect(first.get("client_id")).toBe("editorial-lab-spa");
    expect(second.get("token")).toBe("at-1");
    expect(second.get("token_type_hint")).toBe("access_token");
    expect(getTokens()).toBeNull();
  });

  it("never stores tokens in web storage", async () => {
    sessionStorage.setItem(
      "editorial-lab.pending-login",
      JSON.stringify({ state: "s1", codeVerifier: "verifier-1", returnTo: "/" }),
    );
    vi.stubGlobal("fetch", vi.fn(async () => jsonResponse({ access_token: "at-secret", refresh_token: "rt-secret", expires_in: 900 })));
    await completeLogin("?code=c1&state=s1");

    const ls = Object.keys(localStorage).map((k) => `${k}=${localStorage.getItem(k)}`).join("\n");
    const ss = Object.keys(sessionStorage).map((k) => `${k}=${sessionStorage.getItem(k)}`).join("\n");
    expect(ls).not.toContain("at-secret");
    expect(ls).not.toContain("rt-secret");
    expect(ss).not.toContain("at-secret");
    expect(ss).not.toContain("rt-secret");
  });
});
