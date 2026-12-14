// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

// Node's Request rejects relative URLs, browsers resolve them against the page origin.
class BrowserRequest extends Request {
  constructor(input: RequestInfo | URL, init?: RequestInit) {
    super(typeof input === "string" ? new URL(input, "http://localhost:5173") : input, init);
  }
}

vi.stubGlobal("Request", BrowserRequest);

const { apiClient, setAccessTokenProvider, setUnauthorizedHandler } = await import("./client");

const jsonResponse = (status: number, body = "{}") =>
  new Response(body, { status, headers: { "Content-Type": "application/json" } });

const sentRequest = async (fetchMock: (input: Request) => Promise<Response>) => {
  const spy = vi.fn(fetchMock);
  await apiClient.GET("/me", { fetch: spy });
  return spy.mock.calls[0]?.[0] as Request;
};

afterEach(() => {
  setAccessTokenProvider(() => null);
  setUnauthorizedHandler(null);
  // keep Request stub; only clear fetch stub
  // @ts-expect-error - cleanup test global
  globalThis.fetch = undefined;
});

describe("apiClient auth middleware", () => {
  it("adds the Bearer header when the provider returns a token", async () => {
    setAccessTokenProvider(() => "token-1");

    const request = await sentRequest(async () => jsonResponse(200));

    expect(request?.headers.get("Authorization")).toBe("Bearer token-1");
  });

  it("supports an async provider", async () => {
    setAccessTokenProvider(async () => "token-async");

    const request = await sentRequest(async () => jsonResponse(200));

    expect(request?.headers.get("Authorization")).toBe("Bearer token-async");
  });

  it("omits the Authorization header when there is no token", async () => {
    setAccessTokenProvider(() => null);

    const request = await sentRequest(async () => jsonResponse(200));

    expect(request?.headers.get("Authorization")).toBeNull();
  });

  it("on 401 calls the handler and replays once with the new token", async () => {
    setAccessTokenProvider(() => "expired");
    setUnauthorizedHandler(async () => "fresh");

    const fetchMock = vi.fn(async () => jsonResponse(401, "{}"));
    const replayFetch = vi.fn(async (input: Request) => {
      expect(input.headers.get("Authorization")).toBe("Bearer fresh");
      return jsonResponse(200, '{"id":"1","username":"u","memberships":[]}');
    });
    vi.stubGlobal("fetch", replayFetch);

    const result = await apiClient.GET("/me", { fetch: fetchMock });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(replayFetch).toHaveBeenCalledTimes(1);
    expect(result.response.status).toBe(200);
  });

  it("returns the second 401 as-is (no infinite replay)", async () => {
    setAccessTokenProvider(() => "expired");
    setUnauthorizedHandler(async () => "fresh");

    const fetchMock = vi.fn(async () => jsonResponse(401, "{}"));
    const replayFetch = vi.fn(async () => jsonResponse(401, "{}"));
    vi.stubGlobal("fetch", replayFetch);

    const result = await apiClient.GET("/me", { fetch: fetchMock });

    expect(replayFetch).toHaveBeenCalledTimes(1);
    expect(result.response.status).toBe(401);
  });

  it("does not replay when the handler returns null", async () => {
    setAccessTokenProvider(() => "expired");
    setUnauthorizedHandler(async () => null);

    const fetchMock = vi.fn(async () => jsonResponse(401, "{}"));
    const replayFetch = vi.fn(async () => jsonResponse(200, "{}"));
    vi.stubGlobal("fetch", replayFetch);

    const result = await apiClient.GET("/me", { fetch: fetchMock });

    expect(replayFetch).not.toHaveBeenCalled();
    expect(result.response.status).toBe(401);
  });

  it("preserves request body on replay", async () => {
    setAccessTokenProvider(() => "expired");
    setUnauthorizedHandler(async () => "fresh");

    const fetchMock = vi.fn(async () => jsonResponse(401, "{}"));
    const replayFetch = vi.fn(async (input: Request) => {
      const body = await input.clone().text();
      expect(body).toContain('"firstName":"A"');
      expect(input.headers.get("Authorization")).toBe("Bearer fresh");
      return jsonResponse(200, '{"id":"1","username":"u","memberships":[]}');
    });
    vi.stubGlobal("fetch", replayFetch);

    const result = await apiClient.PATCH("/me", {
      body: { firstName: "A" },
      fetch: fetchMock,
    });

    expect(result.response.status).toBe(200);
    expect(replayFetch).toHaveBeenCalledTimes(1);
  });
});
