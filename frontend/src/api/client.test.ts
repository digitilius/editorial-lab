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

const { apiClient, setAccessTokenProvider } = await import("./client");

const jsonFetch = () => vi.fn(async (_input: Request) => new Response("{}", { status: 200 }));

const sentRequest = async (fetchMock: ReturnType<typeof jsonFetch>) => {
  await apiClient.GET("/me", { fetch: fetchMock });
  return fetchMock.mock.calls[0]?.[0];
};

afterEach(() => {
  setAccessTokenProvider(() => null);
});

describe("apiClient auth middleware", () => {
  it("adds the Bearer header when the provider returns a token", async () => {
    setAccessTokenProvider(() => "token-1");

    const request = await sentRequest(jsonFetch());

    expect(request?.headers.get("Authorization")).toBe("Bearer token-1");
  });

  it("omits the Authorization header when there is no token", async () => {
    setAccessTokenProvider(() => null);

    const request = await sentRequest(jsonFetch());

    expect(request?.headers.get("Authorization")).toBeNull();
  });
});
