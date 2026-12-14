// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { ApiError, isConflict, unwrap } from "./problem";

const problemResponse = (status: number, body: string | null) =>
  new Response(body, {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

describe("unwrap", () => {
  it("returns response data for a successful call", async () => {
    const result = await unwrap({
      data: { id: "article-1" },
      response: new Response(null, { status: 200 }),
    });

    expect(result).toEqual({ id: "article-1" });
  });

  it("throws ApiError with the problem fields of a 409 response", async () => {
    const body = JSON.stringify({
      type: "about:blank",
      title: "Конфликт",
      status: 409,
      detail: "Черновик изменён другим пользователем",
      code: "STALE_REVISION",
    });

    await expect(unwrap({ response: problemResponse(409, body) })).rejects.toMatchObject({
      name: "ApiError",
      status: 409,
      problem: { code: "STALE_REVISION", title: "Конфликт" },
      message: "Черновик изменён другим пользователем",
    });
  });

  it("falls back to the HTTP status when a 503 has an empty body", async () => {
    await expect(unwrap({ response: problemResponse(503, null) })).rejects.toMatchObject({
      status: 503,
      problem: { status: 503, title: "HTTP 503" },
    });
  });
});

describe("ApiError", () => {
  it("is recognized as a conflict by status", () => {
    const error = new ApiError(409, { title: "Конфликт", status: 409 });

    expect(isConflict(error)).toBe(true);
    expect(isConflict(new ApiError(500, {}))).toBe(false);
    expect(isConflict(new Error("network"))).toBe(false);
  });
});
