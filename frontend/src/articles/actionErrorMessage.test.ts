// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { ApiError } from "../api/problem";
import { actionErrorMessage, shouldInvalidatePanelOnActionError } from "./actionErrorMessage";

describe("actionErrorMessage", () => {
  it("maps 409 NOT_ASSIGNEE", () => {
    expect(
      actionErrorMessage(
        new ApiError(409, { title: "Конфликт", status: 409, code: "NOT_ASSIGNEE" }),
      ),
    ).toBe("Задачу уже взял другой участник или вы не исполнитель");
  });

  it("maps 409 TRANSITION_BLOCKED with blockers", () => {
    expect(
      actionErrorMessage(
        new ApiError(409, {
          title: "Заблокировано",
          status: 409,
          code: "TRANSITION_BLOCKED",
          blockers: [
            { kind: "finding", title: "Нужно исправить факт" },
            { kind: "run", title: "Запущена проверка" },
          ],
        }),
      ),
    ).toBe("Переход заблокирован: Нужно исправить факт, Запущена проверка");
  });

  it("maps 422 TRANSITION_BLOCKED with blockers", () => {
    expect(
      actionErrorMessage(
        new ApiError(422, {
          title: "Заблокировано",
          status: 422,
          code: "TRANSITION_BLOCKED",
          blockers: [{ kind: "finding", title: "Обязательная находка" }],
        }),
      ),
    ).toBe("Переход заблокирован: Обязательная находка");
  });

  it("maps 409 DRAFT_DIRTY", () => {
    expect(
      actionErrorMessage(
        new ApiError(409, { title: "Конфликт", status: 409, code: "DRAFT_DIRTY" }),
      ),
    ).toBe("Есть несохранённые изменения черновика");
  });

  it("maps 409 CONFLICT to refresh message", () => {
    expect(
      actionErrorMessage(new ApiError(409, { title: "Конфликт", status: 409, code: "CONFLICT" })),
    ).toBe("Состояние изменилось, обновите карточку");
  });

  it("maps 403", () => {
    expect(actionErrorMessage(new ApiError(403, { title: "Нет доступа", status: 403 }))).toBe(
      "Недостаточно прав для этого действия",
    );
  });

  it("maps 503", () => {
    expect(
      actionErrorMessage(
        new ApiError(503, { title: "Недоступно", status: 503, code: "ENGINE_UNAVAILABLE" }),
      ),
    ).toBe("Движок процессов недоступен, попробуйте ещё раз");
  });

  it("uses message for 422 and fallback", () => {
    expect(
      actionErrorMessage(
        new ApiError(422, { title: "Ошибка", status: 422, detail: "Неверный переход" }),
      ),
    ).toBe("Неверный переход");
    expect(actionErrorMessage(new Error("boom"))).toBe("boom");
    expect(actionErrorMessage("x")).toBe("Не удалось выполнить действие");
  });
});

describe("shouldInvalidatePanelOnActionError", () => {
  it("invalidates on 409 conflicts except blocked transitions and dirty drafts", () => {
    expect(
      shouldInvalidatePanelOnActionError(
        new ApiError(409, { title: "Конфликт", status: 409, code: "CONFLICT" }),
      ),
    ).toBe(true);
    expect(
      shouldInvalidatePanelOnActionError(
        new ApiError(409, { title: "Конфликт", status: 409, code: "NOT_ASSIGNEE" }),
      ),
    ).toBe(true);
    expect(shouldInvalidatePanelOnActionError(new ApiError(503, { title: "x", status: 503 }))).toBe(
      false,
    );
  });
});
