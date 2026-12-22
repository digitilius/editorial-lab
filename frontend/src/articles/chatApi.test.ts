// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../api/problem";
import {
  cancelChat,
  chatMutationErrorMessage,
  listChat,
  postChat,
} from "./chatApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const chatPath = `/api/v1/articles/${articleId}/chat`;
const cancelPath = `/api/v1/articles/${articleId}/chat/cancel`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const emptyResponse = (status: number) => new Response(null, { status });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("chatMutationErrorMessage", () => {
  it("maps status codes to Russian messages", () => {
    expect(chatMutationErrorMessage("post", new ApiError(403, { title: "Forbidden" }))).toBe(
      "Недостаточно прав",
    );
    expect(chatMutationErrorMessage("post", new ApiError(404, { title: "Not found" }))).toBe(
      "Материал не найден",
    );
    expect(chatMutationErrorMessage("post", new ApiError(409, { title: "Conflict" }))).toBe(
      "Агент уже отвечает",
    );
    expect(chatMutationErrorMessage("cancel", new ApiError(409, { title: "Conflict" }))).toBe(
      "Агент сейчас не отвечает",
    );
    expect(chatMutationErrorMessage("post", new ApiError(429, { title: "Too many" }))).toBe(
      "Слишком много запросов. Попробуйте позже",
    );
    expect(chatMutationErrorMessage("post", new TypeError("network"))).toBe("Нет связи с сервером");
    expect(
      chatMutationErrorMessage(
        "post",
        new ApiError(400, { title: "Bad", detail: "text too long" }),
      ),
    ).toBe("Не удалось отправить сообщение: text too long");
  });
});

describe("chat API calls", () => {
  it("lists chat messages", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("GET");
      expect(new URL(input.url).pathname).toBe(chatPath);
      return jsonResponse(200, [{ id: "m1", authorKind: "human", text: "Hi", at: "2026-01-01T00:00:00Z" }]);
    });
    vi.stubGlobal("fetch", fetchMock);

    const messages = await listChat(articleId);
    expect(messages).toHaveLength(1);
  });

  it("posts a chat message", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe(chatPath);
      const body = await input.clone().json();
      expect(body).toEqual({ text: "Привет" });
      return jsonResponse(202, {
        id: "m2",
        authorKind: "human",
        text: "Привет",
        at: "2026-01-01T00:00:00Z",
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const message = await postChat(articleId, { text: "Привет" });
    expect(message.id).toBe("m2");
  });

  it("cancels chat generation", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe(cancelPath);
      return emptyResponse(204);
    });
    vi.stubGlobal("fetch", fetchMock);

    await cancelChat(articleId);
  });
});