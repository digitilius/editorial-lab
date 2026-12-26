// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { ApiError } from "../api/problem";

export type DigestErrorContext = "list" | "get" | "start" | "patch" | "complete";

function withDetail(base: string, error: ApiError): string {
  const detail = error.problem.detail?.trim();
  if (detail && detail !== base) {
    return `${base}: ${detail}`;
  }
  return base;
}

export function digestErrorMessage(error: unknown, context: DigestErrorContext): string {
  if (!(error instanceof ApiError)) {
    return error instanceof Error && error.message
      ? error.message
      : "Неизвестная ошибка";
  }

  const { status, problem } = error;

  if (status === 403) {
    return withDetail("Недостаточно прав", error);
  }

  if (status === 404) {
    if (context === "list" || context === "start") {
      return withDetail("Редакция не найдена", error);
    }
    return withDetail("Дайджест не найден", error);
  }

  if (status === 409) {
    if (context === "start") {
      return withDetail("Дайджест уже запущен", error);
    }
    return withDetail("Состояние дайджеста изменилось, обновите страницу", error);
  }

  if (status === 422) {
    return error.message || problem.detail || "Некорректный запрос";
  }

  if (status === 503) {
    return "Движок процессов недоступен, попробуйте ещё раз";
  }

  return error.message || "Неизвестная ошибка";
}

export function shouldRefetchDigestOnError(error: unknown): boolean {
  return error instanceof ApiError && error.status === 409;
}