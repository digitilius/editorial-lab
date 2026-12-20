// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { ApiError } from "../api/problem";

export function actionErrorMessage(error: unknown): string {
  if (!(error instanceof ApiError)) {
    return error instanceof Error && error.message
      ? error.message
      : "Не удалось выполнить действие";
  }
  const { status, problem } = error;
  if (problem.code === "TRANSITION_BLOCKED") {
    const titles = (problem.blockers ?? []).map((b) => b.title).filter((t) => t.length > 0);
    return titles.length > 0
      ? `Переход заблокирован: ${titles.join(", ")}`
      : "Переход заблокирован";
  }
  if (status === 409) {
    switch (problem.code) {
      case "NOT_ASSIGNEE":
        return "Задачу уже взял другой участник или вы не исполнитель";
      case "DRAFT_DIRTY":
        return "Есть несохранённые изменения черновика";
      case "CONFLICT":
      default:
        return "Состояние изменилось, обновите карточку";
    }
  }
  if (status === 403) return "Недостаточно прав для этого действия";
  if (status === 503) return "Движок процессов недоступен, попробуйте ещё раз";
  if (status === 422) return error.message;
  return error.message || "Не удалось выполнить действие";
}

export function shouldInvalidatePanelOnActionError(error: unknown): boolean {
  if (!(error instanceof ApiError)) {
    return false;
  }
  const code = problemCode(error);
  if (code === "TRANSITION_BLOCKED" || code === "DRAFT_DIRTY") {
    return false;
  }
  return error.status === 409;
}

function problemCode(error: ApiError): string {
  return typeof error.problem.code === "string" ? error.problem.code : "";
}
