// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../api/problem";
import {
  addSourceFile,
  addSourceJson,
  deleteSource,
  listSources,
  sourceMutationErrorMessage,
  validateSourceForm,
} from "./sourcesApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const sourcesPath = `/api/v1/articles/${articleId}/sources`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("validateSourceForm", () => {
  it("requires text for notes and transcripts", () => {
    expect(validateSourceForm("note", {})).toEqual({ text: "Введите текст" });
    expect(validateSourceForm("transcript", { text: "  " })).toEqual({ text: "Введите текст" });
  });

  it("requires url for link sources", () => {
    expect(validateSourceForm("url", {})).toEqual({ url: "Введите ссылку" });
  });

  it("validates file presence, extension and size", () => {
    expect(validateSourceForm("file", {})).toEqual({ file: "Выберите файл" });
    const bad = new File(["x"], "notes.pdf", { type: "application/pdf" });
    expect(validateSourceForm("file", { file: bad })).toEqual({
      file: "Нужен файл .txt, .md или .docx",
    });
    const huge = new File([new Uint8Array(21 * 1024 * 1024)], "big.txt");
    expect(validateSourceForm("file", { file: huge })).toEqual({ file: "Файл больше 20 МБ" });
  });
});

describe("sourceMutationErrorMessage", () => {
  it("maps status codes to Russian messages", () => {
    expect(
      sourceMutationErrorMessage("add", new ApiError(403, { title: "Forbidden", code: "ROLE_REQUIRED" })),
    ).toBe("Недостаточно прав");
    expect(
      sourceMutationErrorMessage("delete", new ApiError(404, { title: "Not found", code: "NOT_FOUND" })),
    ).toBe("Источник или материал не найден");
    expect(sourceMutationErrorMessage("add", new TypeError("network"))).toBe("Нет связи с сервером");
    expect(
      sourceMutationErrorMessage(
        "add",
        new ApiError(400, { title: "Bad", code: "VALIDATION", detail: "URL sources are disabled" }),
      ),
    ).toBe("Не удалось добавить источник: URL sources are disabled");
  });
});

describe("sources API calls", () => {
  it("lists sources", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("GET");
      expect(new URL(input.url).pathname).toBe(sourcesPath);
      return jsonResponse(200, [{ id: "s1", kind: "note", title: "t", addedAt: "2026-01-01T00:00:00Z" }]);
    });
    vi.stubGlobal("fetch", fetchMock);

    const items = await listSources(articleId);
    expect(items).toHaveLength(1);
  });

  it("posts JSON for note sources", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe(sourcesPath);
      expect(input.headers.get("Content-Type")).toContain("application/json");
      expect(await input.clone().json()).toEqual({ kind: "note", text: "hello" });
      return jsonResponse(201, { id: "s2", kind: "note", title: "", textPreview: "hello", addedAt: "2026-01-01T00:00:00Z" });
    });
    vi.stubGlobal("fetch", fetchMock);

    await addSourceJson(articleId, { kind: "note", text: "hello" });
  });

  it("posts multipart for file sources", async () => {
    const file = new File(["body"], "notes.md", { type: "text/markdown" });
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe(sourcesPath);
      expect(input.headers.get("Content-Type") ?? "").not.toContain("application/json");
      const form = await input.clone().formData();
      expect(form.get("file")).toBeInstanceOf(File);
      expect(form.get("title")).toBe("Title");
      return jsonResponse(201, { id: "s3", kind: "file", title: "Title", addedAt: "2026-01-01T00:00:00Z" });
    });
    vi.stubGlobal("fetch", fetchMock);

    await addSourceFile(articleId, file, "Title");
  });

  it("deletes a source", async () => {
    const sourceId = "00000000-0000-4000-8000-000000000201";
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("DELETE");
      expect(new URL(input.url).pathname).toBe(`/api/v1/sources/${sourceId}`);
      return new Response(null, { status: 204 });
    });
    vi.stubGlobal("fetch", fetchMock);

    await deleteSource(sourceId);
  });
});