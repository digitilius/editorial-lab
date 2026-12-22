// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../api/problem";
import {
  ImportFailedError,
  ImportTimeoutError,
  createFromImport,
  createFromPaste,
  createFromWriter,
  fieldErrors,
  splitServerErrors,
  uploadDocx,
} from "./createArticle";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("createFromPaste", () => {
  it("sends the exact JSON payload and omits empty optional fields", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe("/api/v1/articles");
      expect(await input.clone().json()).toEqual({
        office: "office-1",
        title: "My article",
        source: "paste",
        text: "Hello\nworld",
        textFormat: "markdown",
      });
      return jsonResponse(201, { id: "article-1", title: "My article" });
    });
    vi.stubGlobal("fetch", fetchMock);

    const article = await createFromPaste({
      office: "office-1",
      title: "  My article  ",
      text: "Hello\nworld",
      textFormat: "markdown",
      requirementsText: "   ",
      deadline: "",
    });

    expect(article.id).toBe("article-1");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("uploadDocx", () => {
  it("sends multipart with file and office, polls pending then done", async () => {
    const file = new File(["docx-content"], "story.docx", {
      type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    });
    const calls: Array<{ url: string; method: string; body?: FormData; contentType: string | null }> = [];
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      const entry: { url: string; method: string; body?: FormData; contentType: string | null } = {
        url: url.pathname,
        method: input.method,
        contentType: input.headers.get("Content-Type"),
      };
      if (input.method === "POST") {
        entry.body = await input.clone().formData();
      }
      calls.push(entry);

      if (url.pathname === "/api/v1/imports") {
        return jsonResponse(202, { id: "import-1", status: "pending", warnings: [] });
      }
      if (url.pathname === "/api/v1/imports/import-1") {
        const poll = calls.filter((call) => call.url === "/api/v1/imports/import-1").length;
        if (poll === 1) {
          return jsonResponse(200, { id: "import-1", status: "pending", warnings: [] });
        }
        return jsonResponse(200, { id: "import-1", status: "done", warnings: ["warn 1"] });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const result = await uploadDocx("office-1", file, { pollIntervalMs: 0, timeoutMs: 1000 });

    expect(result).toEqual({ id: "import-1", status: "done", warnings: ["warn 1"] });
    expect(calls[0]).toMatchObject({ url: "/api/v1/imports", method: "POST" });
    expect(calls[0]?.contentType ?? "").not.toContain("application/json");
    const form = calls[0]?.body as FormData;
    expect(form.get("office")).toBe("office-1");
    const sentFile = form.get("file");
    expect(sentFile).toBeInstanceOf(File);
    expect((sentFile as File).name).toBe("story.docx");
    expect(calls.filter((call) => call.url === "/api/v1/imports/import-1")).toHaveLength(2);
  });

  it("throws ImportFailedError with warnings on failed import", async () => {
    const file = new File(["x"], "story.docx");
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports") {
        return jsonResponse(202, { id: "import-2", status: "failed", warnings: ["bad docx"] });
      }
      return jsonResponse(404, {});
    });
    vi.stubGlobal("fetch", fetchMock);

    await expect(uploadDocx("office-1", file, { pollIntervalMs: 0, timeoutMs: 1000 })).rejects.toBeInstanceOf(
      ImportFailedError,
    );
    await expect(uploadDocx("office-1", file, { pollIntervalMs: 0, timeoutMs: 1000 })).rejects.toMatchObject({
      warnings: ["bad docx"],
    });
  });

  it("throws ImportTimeoutError when import stays pending", async () => {
    const file = new File(["x"], "story.docx");
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports") {
        return jsonResponse(202, { id: "import-3", status: "pending", warnings: [] });
      }
      return jsonResponse(200, { id: "import-3", status: "pending", warnings: [] });
    });
    vi.stubGlobal("fetch", fetchMock);

    await expect(uploadDocx("office-1", file, { pollIntervalMs: 0, timeoutMs: 0 })).rejects.toBeInstanceOf(
      ImportTimeoutError,
    );
  });
});

describe("createFromWriter", () => {
  it("sends source writer with trimmed title and omits empty optional fields", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("POST");
      expect(new URL(input.url).pathname).toBe("/api/v1/articles");
      expect(await input.clone().json()).toEqual({
        office: "office-1",
        title: "Writer topic",
        source: "writer",
        textFormat: "plain",
        requirementsText: "Do research",
      });
      return jsonResponse(201, { id: "article-w", title: "Writer topic" });
    });
    vi.stubGlobal("fetch", fetchMock);

    const article = await createFromWriter({
      office: "office-1",
      title: "  Writer topic  ",
      requirementsText: "Do research",
      deadline: "  ",
    });

    expect(article.id).toBe("article-w");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("createFromImport", () => {
  it("sends source upload and importId", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(await input.clone().json()).toEqual({
        office: "office-1",
        title: "Imported",
        source: "upload",
        importId: "import-1",
        textFormat: "plain",
        requirementsText: "reqs",
      });
      return jsonResponse(201, { id: "article-2", title: "Imported" });
    });
    vi.stubGlobal("fetch", fetchMock);

    const article = await createFromImport({
      office: "office-1",
      title: "Imported",
      importId: "import-1",
      requirementsText: "reqs",
      deadline: "",
    });

    expect(article.id).toBe("article-2");
  });
});

describe("fieldErrors", () => {
  it("maps /title and #/text and ignores unknown pointers", () => {
    const error = new ApiError(422, {
      title: "Validation failed",
      status: 422,
      errors: [
        { pointer: "/title", message: "Too short" },
        { pointer: "#/text", message: "Required" },
        { pointer: "/unknown", message: "Nope" },
        { pointer: "office", message: "Bad office" },
      ],
    });

    expect(fieldErrors(error)).toEqual({ title: "Too short", text: "Required", office: "Bad office" });
  });

  it("returns empty object for non-ApiError", () => {
    expect(fieldErrors(new Error("boom"))).toEqual({});
  });
});

describe("splitServerErrors", () => {
  it("maps /importId to the file field when file is visible", () => {
    const error = new ApiError(422, {
      title: "Validation failed",
      status: 422,
      errors: [{ pointer: "/importId", message: "Import not found" }],
    });

    expect(splitServerErrors(error, new Set(["file", "title"]))).toEqual({
      fields: { file: "Import not found" },
      other: [],
    });
  });

  it("collects messages for non-visible or unknown fields into other without duplicates", () => {
    const error = new ApiError(422, {
      title: "Validation failed",
      status: 422,
      errors: [
        { pointer: "/office", message: "Office is required" },
        { pointer: "/unknown", message: "Unknown problem" },
        { pointer: "nope", message: "Unknown problem" },
        { pointer: "/title", message: "Title is required" },
      ],
    });

    expect(splitServerErrors(error, new Set(["title"]))).toEqual({
      fields: { title: "Title is required" },
      other: ["Office is required", "Unknown problem"],
    });
  });
});
