// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { ApiError } from "../api/problem";
import { digestErrorMessage, shouldRefetchDigestOnError } from "./digestErrorMessage";

function apiError(status: number, detail?: string): ApiError {
  return new ApiError(status, { status, title: "Ошибка", detail });
}

describe("digestErrorMessage", () => {
  it("maps 403 with optional detail", () => {
    expect(digestErrorMessage(apiError(403), "get")).toBe("Недостаточно прав");
    expect(digestErrorMessage(apiError(403, "запрещено"), "patch")).toBe(
      "Недостаточно прав: запрещено",
    );
  });

  it("maps 404 by context", () => {
    expect(digestErrorMessage(apiError(404), "list")).toBe("Редакция не найдена");
    expect(digestErrorMessage(apiError(404), "get")).toBe("Дайджест не найден");
  });

  it("maps 409 for start vs patch/complete", () => {
    expect(digestErrorMessage(apiError(409), "start")).toBe("Дайджест уже запущен");
    expect(digestErrorMessage(apiError(409), "complete")).toBe(
      "Состояние дайджеста изменилось, обновите страницу",
    );
  });

  it("maps 503", () => {
    expect(digestErrorMessage(apiError(503), "complete")).toBe(
      "Движок процессов недоступен, попробуйте ещё раз",
    );
  });
});

describe("shouldRefetchDigestOnError", () => {
  it("is true for 409", () => {
    expect(shouldRefetchDigestOnError(apiError(409))).toBe(true);
    expect(shouldRefetchDigestOnError(apiError(403))).toBe(false);
  });
});