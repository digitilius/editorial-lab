// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { ApiError } from "../api/problem";
import {
  isWriterDraftAlreadyInProgress,
  writerDraftErrorMessage,
} from "./writerDraftApi";

describe("writerDraftErrorMessage", () => {
  it("maps network errors", () => {
    expect(writerDraftErrorMessage(new Error("fail"))).toBe("Нет связи с сервером");
  });

  it("maps 403", () => {
    expect(writerDraftErrorMessage(new ApiError(403, { title: "Forbidden", status: 403 }))).toBe(
      "Недостаточно прав",
    );
  });

  it("maps 404", () => {
    expect(writerDraftErrorMessage(new ApiError(404, { title: "Not found", status: 404 }))).toBe(
      "Материал не найден",
    );
  });

  it("maps 429", () => {
    expect(writerDraftErrorMessage(new ApiError(429, { title: "Rate", status: 429 }))).toBe(
      "Слишком много запросов. Попробуйте позже",
    );
  });

  it("maps 422 outline and source details", () => {
    expect(
      writerDraftErrorMessage(
        new ApiError(422, {
          title: "Validation",
          status: 422,
          detail: "Outline has no items",
        }),
      ),
    ).toBe("Сначала составьте план");
    expect(
      writerDraftErrorMessage(
        new ApiError(422, {
          title: "Validation",
          status: 422,
          detail: "Article has no source document with text",
        }),
      ),
    ).toBe("Добавьте хотя бы один источник с текстом");
    expect(
      writerDraftErrorMessage(
        new ApiError(422, { title: "Validation", status: 422, detail: "Something else" }),
      ),
    ).toBe("Не выполнены условия для черновика");
  });

  it("maps 409 variants without English details", () => {
    expect(
      writerDraftErrorMessage(
        new ApiError(409, {
          title: "Conflict",
          status: 409,
          detail: "Writer draft already in progress",
        }),
      ),
    ).toBe("Черновик уже пишется");
    expect(
      writerDraftErrorMessage(
        new ApiError(409, {
          title: "Conflict",
          status: 409,
          detail: "Chat generation already in progress",
        }),
      ),
    ).toBe("Агент уже отвечает в чате");
    expect(
      writerDraftErrorMessage(
        new ApiError(409, {
          title: "Conflict",
          status: 409,
          detail: "Article already has a committed version",
        }),
      ),
    ).toBe("Состояние материала изменилось, обновите страницу");
    expect(
      writerDraftErrorMessage(
        new ApiError(409, { title: "Conflict", status: 409, detail: "Unknown conflict" }),
      ),
    ).toBe("Сейчас нельзя запустить черновик");
  });

  it("detects draft already in progress for resume polling", () => {
    const error = new ApiError(409, {
      title: "Conflict",
      status: 409,
      detail: "Writer draft already in progress",
    });
    expect(isWriterDraftAlreadyInProgress(error)).toBe(true);
    expect(
      isWriterDraftAlreadyInProgress(
        new ApiError(409, { title: "Conflict", status: 409, detail: "Chat generation already in progress" }),
      ),
    ).toBe(false);
  });
});