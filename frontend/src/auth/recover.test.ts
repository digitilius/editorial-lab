// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { completeLogin, recoverAccessToken } from "./oauth";
import { savePendingLogin } from "./pendingLogin";
import { clearTokens, getTokens, setTokens } from "./tokenStore";

const tokenResponse = (access: string, refresh: string) =>
  new Response(JSON.stringify({ access_token: access, refresh_token: refresh, expires_in: 900 }), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  clearTokens();
  sessionStorage.clear();
  vi.unstubAllGlobals();
});

describe("recoverAccessToken", () => {
  it("refreshes when the failed request used the current access token", async () => {
    setTokens({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: Date.now() + 60_000 });
    const fetchMock = vi.fn(async (_url: string, _init?: RequestInit) => tokenResponse("at-2", "rt-2"));
    vi.stubGlobal("fetch", fetchMock);

    await expect(recoverAccessToken("Bearer at-1")).resolves.toBe("at-2");

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(getTokens()?.refreshToken).toBe("rt-2");
  });

  it("reuses tokens that another request has refreshed already", async () => {
    setTokens({ accessToken: "at-2", refreshToken: "rt-2", expiresAt: Date.now() + 60_000 });
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    await expect(recoverAccessToken("Bearer at-1")).resolves.toBe("at-2");

    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("returns null and drops the session when the refresh token is rejected", async () => {
    setTokens({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: Date.now() + 60_000 });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(JSON.stringify({ error: "invalid_grant" }), { status: 400 })),
    );

    await expect(recoverAccessToken("Bearer at-1")).resolves.toBeNull();

    expect(getTokens()).toBeNull();
  });
});

describe("completeLogin return path", () => {
  it("falls back to / for a return path that is not a same-origin path", async () => {
    savePendingLogin({ state: "s1", codeVerifier: "v1", returnTo: "//evil.example/path" });
    vi.stubGlobal("fetch", vi.fn(async () => tokenResponse("at-1", "rt-1")));

    await expect(completeLogin("?code=c1&state=s1")).resolves.toBe("/");
  });
});
