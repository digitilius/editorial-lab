// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../api/problem";
import {
  decideFindingsBatch,
  getPassport,
  listFindings,
  postDiscussion,
  startRuns,
} from "./findingsApi";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, body: string) =>
  new Response(body, {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("listFindings", () => {
  it("requests findings with filter query parameters", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      expect(input.method).toBe("GET");
      expect(url.pathname).toBe("/api/v1/articles/article-1/findings");
      expect(url.searchParams.get("status")).toBe("open");
      expect(url.searchParams.get("severity")).toBe("mandatory");
      return jsonResponse(200, [{ id: "finding-1" }]);
    });
    vi.stubGlobal("fetch", fetchMock);

    const findings = await listFindings("article-1", { status: "open", severity: "mandatory" });

    expect(findings).toEqual([{ id: "finding-1" }]);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("getPassport", () => {
  it("GETs the article runs passport", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      expect(input.method).toBe("GET");
      expect(url.pathname).toBe("/api/v1/articles/article-2/runs");
      return jsonResponse(200, [{ id: "run-1", status: "done" }]);
    });
    vi.stubGlobal("fetch", fetchMock);

    const runs = await getPassport("article-2");

    expect(runs).toEqual([{ id: "run-1", status: "done" }]);
  });
});

describe("decideFindingsBatch", () => {
  it("POSTs findingIds and decision", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe("/api/v1/findings/decisions");
      expect(await input.clone().json()).toEqual({
        findingIds: ["f-1", "f-2"],
        decision: { decision: "accept", remember: false },
      });
      return jsonResponse(200, []);
    });
    vi.stubGlobal("fetch", fetchMock);

    await decideFindingsBatch({
      findingIds: ["f-1", "f-2"],
      decision: { decision: "accept", remember: false },
    });

    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("startRuns", () => {
  it("POSTs a run request for the article", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      expect(input.method).toBe("POST");
      expect(url.pathname).toBe("/api/v1/articles/article-3/runs");
      expect(await input.clone().json()).toEqual({ types: ["typography"], scope: "full" });
      return jsonResponse(202, [{ id: "run-new", status: "queued" }]);
    });
    vi.stubGlobal("fetch", fetchMock);

    const runs = await startRuns("article-3", { types: ["typography"], scope: "full" });

    expect(runs).toEqual([{ id: "run-new", status: "queued" }]);
  });
});

describe("postDiscussion", () => {
  it("POSTs discussion text for a finding", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      expect(input.method).toBe("POST");
      expect(url.pathname).toBe("/api/v1/findings/finding-9/discussion");
      expect(await input.clone().json()).toEqual({ text: "Looks good" });
      return jsonResponse(201, { id: "d-1", text: "Looks good" });
    });
    vi.stubGlobal("fetch", fetchMock);

    const message = await postDiscussion("finding-9", { text: "Looks good" });

    expect(message.id).toBe("d-1");
  });
});

describe("ApiError propagation", () => {
  it("throws ApiError on non-2xx responses", async () => {
    const fetchMock = vi.fn(async () =>
      problemResponse(
        403,
        JSON.stringify({ title: "Forbidden", status: 403, detail: "No access" }),
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(listFindings("article-x")).rejects.toBeInstanceOf(ApiError);
    await expect(listFindings("article-x")).rejects.toMatchObject({
      status: 403,
      problem: { title: "Forbidden", status: 403 },
    });
  });
});