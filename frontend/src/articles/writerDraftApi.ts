// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type JobAccepted = components["schemas"]["JobAccepted"];

const WRITER_DRAFT_IN_PROGRESS = "Writer draft already in progress";

export async function startWriterDraft(articleId: string): Promise<JobAccepted> {
  return (await unwrap(
    await apiClient.POST("/articles/{id}/writer/draft", {
      params: { path: { id: articleId } },
    }),
  )) as JobAccepted;
}

export function isWriterDraftAlreadyInProgress(error: unknown): boolean {
  if (!(error instanceof ApiError) || error.status !== 409) {
    return false;
  }
  const detail = error.problem.detail?.trim();
  return detail === WRITER_DRAFT_IN_PROGRESS;
}

function map409Detail(detail: string | undefined): string {
  const normalized = detail?.trim() ?? "";
  if (normalized === WRITER_DRAFT_IN_PROGRESS) {
    return "Черновик уже пишется";
  }
  if (normalized === "Chat generation already in progress") {
    return "Агент уже отвечает в чате";
  }
  if (
    normalized === "Article is not a writer article" ||
    normalized === "Article is not on the writer assignment step" ||
    normalized === "Article already has a committed version"
  ) {
    return "Состояние материала изменилось, обновите страницу";
  }
  return "Сейчас нельзя запустить черновик";
}

function map422Detail(detail: string | undefined): string {
  const normalized = detail?.trim() ?? "";
  if (normalized === "Outline has no items") {
    return "Сначала составьте план";
  }
  if (normalized === "Article has no source document with text") {
    return "Добавьте хотя бы один источник с текстом";
  }
  return "Не выполнены условия для черновика";
}

export function writerDraftErrorMessage(error: unknown): string {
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
  if (status === 429) {
    return "Слишком много запросов. Попробуйте позже";
  }
  if (status === 422) {
    return map422Detail(problem.detail);
  }
  if (status === 409) {
    return map409Detail(problem.detail);
  }
  return "Не удалось запустить черновик";
}