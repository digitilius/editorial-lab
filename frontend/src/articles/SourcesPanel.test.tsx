// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import { SourcesPanel } from "./SourcesPanel";

const articleId = "00000000-0000-4000-8000-000000000135";
const sourcesPath = `/api/v1/articles/${articleId}/sources`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, problem: Record<string, unknown>) =>
  new Response(JSON.stringify(problem), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

function sampleSource(
  overrides: Partial<components["schemas"]["SourceDocument"]> &
    Pick<components["schemas"]["SourceDocument"], "id" | "kind">,
): components["schemas"]["SourceDocument"] {
  return {
    title: "",
    addedAt: "2026-03-01T10:30:00Z",
    ...overrides,
  };
}

function renderPanel(
  props: { canMutate?: boolean } = {},
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <SourcesPanel articleId={articleId} {...props} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("SourcesPanel", () => {
  it("renders listed sources with Russian labels and meta", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        return jsonResponse(200, [
          sampleSource({
            id: "src-url",
            kind: "url",
            title: "Сайт",
            url: "https://example.com/article",
            addedBy: { membershipId: "m1", fullName: "Иван Иванов" },
          }),
          sampleSource({
            id: "src-note",
            kind: "note",
            title: "Заметка 1",
            textPreview: "Краткий текст",
          }),
        ]);
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderPanel();

    expect(await screen.findByTestId("source-item-src-url")).toBeInTheDocument();
    expect(screen.getByText(/Ссылка · Сайт/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "https://example.com/article" })).toHaveAttribute(
      "href",
      "https://example.com/article",
    );
    expect(screen.getByText(/Заметка · Заметка 1/)).toBeInTheDocument();
    expect(screen.getByText("Краткий текст")).toBeInTheDocument();
    expect(screen.getByText(/Добавил: Иван Иванов/)).toBeInTheDocument();
  });

  it("shows empty state when there are no sources", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === sourcesPath) {
          return jsonResponse(200, []);
        }
        return jsonResponse(404, { status: 404 });
      }),
    );

    renderPanel();

    expect(await screen.findByTestId("writer-sources-empty")).toHaveTextContent("Источников пока нет");
  });

  it("adds a note and refetches the list", async () => {
    let listCalls = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, []);
        }
        return jsonResponse(200, [
          sampleSource({ id: "new-note", kind: "note", title: "", textPreview: "Новая заметка" }),
        ]);
      }
      if (path === sourcesPath && input.method === "POST") {
        expect(await input.clone().json()).toEqual({ kind: "note", text: "Новая заметка" });
        return jsonResponse(201, sampleSource({ id: "new-note", kind: "note", textPreview: "Новая заметка" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderPanel();
    await screen.findByTestId("writer-sources-empty");

    await user.type(screen.getByLabelText("Текст"), "Новая заметка");
    await user.click(screen.getByTestId("sources-add-submit"));

    await waitFor(() => {
      expect(fetchMock.mock.calls.filter((c) => c[0] instanceof Request && (c[0] as Request).method === "POST")).toHaveLength(1);
    });
    expect(await screen.findByText("Новая заметка")).toBeInTheDocument();
    expect(listCalls).toBeGreaterThanOrEqual(2);
  });

  it("adds a transcript source", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === sourcesPath && input.method === "POST") {
        expect(await input.clone().json()).toEqual({ kind: "transcript", text: "Расшифровка" });
        return jsonResponse(201, sampleSource({ id: "tr", kind: "transcript" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderPanel();
    await screen.findByTestId("writer-sources-empty");
    await user.click(screen.getByText("Расшифровка"));
    await user.type(screen.getByLabelText("Текст"), "Расшифровка");
    await user.click(screen.getByTestId("sources-add-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("adds a url source", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === sourcesPath && input.method === "POST") {
        expect(await input.clone().json()).toEqual({
          kind: "url",
          url: "https://example.org",
          title: "Пример",
        });
        return jsonResponse(201, sampleSource({ id: "u1", kind: "url" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderPanel();
    await screen.findByTestId("writer-sources-empty");
    await user.click(screen.getByText("Ссылка"));
    await user.type(screen.getByLabelText("Название"), "Пример");
    await user.type(screen.getByRole("textbox", { name: "Ссылка" }), "https://example.org");
    await user.click(screen.getByTestId("sources-add-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("adds a file source with multipart body", async () => {
    const file = new File(["content"], "source.txt", { type: "text/plain" });
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === sourcesPath && input.method === "POST") {
        expect(input.headers.get("Content-Type") ?? "").not.toContain("application/json");
        const form = await input.clone().formData();
        expect(form.get("file")).toBeInstanceOf(File);
        return jsonResponse(201, sampleSource({ id: "f1", kind: "file", title: "doc" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup({ applyAccept: false });

    renderPanel();
    await screen.findByTestId("writer-sources-empty");
    await user.click(screen.getByText("Файл"));
    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    await user.upload(fileInput, file);
    await user.click(screen.getByTestId("sources-add-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("shows client validation errors without posting", async () => {
    const fetchMock = vi.fn(async () => jsonResponse(200, []));
    vi.stubGlobal("fetch", fetchMock);

    renderPanel();
    await screen.findByTestId("writer-sources-empty");
    fetchMock.mockClear();
    fireEvent.click(screen.getByTestId("sources-add-submit"));

    expect(await screen.findByText("Введите текст")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("shows server field errors and general problem detail", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === sourcesPath && input.method === "POST") {
        return problemResponse(400, {
          title: "Ошибка",
          status: 400,
          code: "VALIDATION",
          detail: "URL sources are disabled",
          errors: [{ pointer: "/url", message: "Некорректная ссылка" }],
        });
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();

    renderPanel();
    await screen.findByTestId("writer-sources-empty");
    await user.click(screen.getByText("Ссылка"));
    await user.type(screen.getByRole("textbox", { name: "Ссылка" }), "https://bad.example");
    await user.click(screen.getByTestId("sources-add-submit"));

    expect(await screen.findByText("Некорректная ссылка")).toBeInTheDocument();
  });

  it("deletes a source after confirmation via button", async () => {
    const sourceId = "00000000-0000-4000-8000-000000000301";
    let listCalls = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === sourcesPath && input.method === "GET") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, [sampleSource({ id: sourceId, kind: "note", textPreview: "x" })]);
        }
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/sources/${sourceId}` && input.method === "DELETE") {
        return new Response(null, { status: 204 });
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    renderPanel({}, queryClient);
    await screen.findByTestId(`source-item-${sourceId}`);
    fireEvent.click(screen.getByRole("button", { name: "Удалить" }));

    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.sourcesAll(articleId) });
    });
    await waitFor(() => {
      expect(screen.queryByTestId(`source-item-${sourceId}`)).not.toBeInTheDocument();
    });
  });

  it("shows a loader while the list is loading", async () => {
    let resolveList: (value: Response) => void = () => undefined;
    const listPromise = new Promise<Response>((resolve) => {
      resolveList = resolve;
    });
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === sourcesPath) {
        return listPromise;
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderPanel();
    expect(screen.getByLabelText("Загрузка источников")).toBeInTheDocument();
    resolveList(jsonResponse(200, []));
    await screen.findByTestId("writer-sources-empty");
  });

  it("hides mutations when canMutate is false", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === sourcesPath) {
          return jsonResponse(200, [sampleSource({ id: "ro", kind: "note", textPreview: "ro" })]);
        }
        return jsonResponse(404, { status: 404 });
      }),
    );

    renderPanel({ canMutate: false });
    await screen.findByTestId("source-item-ro");
    expect(screen.queryByTestId("sources-add-submit")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Удалить" })).not.toBeInTheDocument();
  });
});