// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type ChatMessage = components["schemas"]["ChatMessage"];
export type ChatMessageCreate = components["schemas"]["ChatMessageCreate"];

export const CHAT_MESSAGE_MAX_CHARS = 32000;

export function chatMutationErrorMessage(
  operation: "post" | "cancel",
  error: unknown,
): string {
  if (!(error instanceof ApiError)) {
    return "Нет связи с сервером";
  }
  const { status, problem } = error;
  if (status === 403) {
    return "Недостаточно прав";
  }
  if (status === 404) {
    return "Материал не найден";
  }
  if (status === 409) {
    return operation === "post" ? "Агент уже отвечает" : "Агент сейчас не отвечает";
  }
  if (status === 429) {
    return "Слишком много запросов. Попробуйте позже";
  }
  if (status === 400 && operation === "post") {
    const detail = problem.detail?.trim();
    return detail ? `Не удалось отправить сообщение: ${detail}` : "Не удалось отправить сообщение";
  }
  const fallback =
    operation === "post" ? "Не удалось отправить сообщение" : "Не удалось отменить ответ";
  return error.message || fallback;
}

export async function listChat(articleId: string, after?: string): Promise<ChatMessage[]> {
  // Cast like getDraft: openapi-fetch's Readable<> widens document tuples, so the response type is not assignable to the schema type.
  return (await unwrap(
    await apiClient.GET("/articles/{id}/chat", {
      params: {
        path: { id: articleId },
        ...(after ? { query: { after } } : {}),
      },
    }),
  )) as ChatMessage[];
}

export async function postChat(
  articleId: string,
  body: ChatMessageCreate,
): Promise<ChatMessage> {
  return (await unwrap(
    await apiClient.POST("/articles/{id}/chat", {
      params: { path: { id: articleId } },
      body,
    }),
  )) as ChatMessage;
}

export async function cancelChat(articleId: string): Promise<void> {
  await unwrap(
    await apiClient.POST("/articles/{id}/chat/cancel", {
      params: { path: { id: articleId } },
    }),
  );
}