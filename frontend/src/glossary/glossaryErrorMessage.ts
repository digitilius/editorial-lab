// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { ApiError, isConflict } from "../api/problem";

function withDetail(base: string, error: ApiError): string {
  const detail = error.problem.detail?.trim();
  if (detail && detail !== base) {
    return `${base}: ${detail}`;
  }
  return base;
}

export function glossaryErrorMessage(error: unknown, context: "detail" | "decision" | "apply"): string {
  if (!(error instanceof ApiError)) {
    return error instanceof Error && error.message ? error.message : "Неизвестная ошибка";
  }

  if (error.status === 403) {
    return withDetail("Недостаточно прав", error);
  }
  if (error.status === 404) {
    return withDetail("Термин не найден", error);
  }
  if (isConflict(error)) {
    if (context === "decision") {
      return withDetail("Решение по термину недоступно в текущем состоянии", error);
    }
    return withDetail("Конфликт данных, обновите страницу", error);
  }
  if (error.status === 503 || error.problem.code === "ENGINE_UNAVAILABLE") {
    return "Движок процессов недоступен, попробуйте ещё раз";
  }
  return error.message || "Неизвестная ошибка";
}