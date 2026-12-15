// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor } from "@tiptap/core";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { ArticlePage } from "./ArticlePage";

const articleId = "00000000-0000-4000-8000-000000000135";
const mediaId = "6f1c0000-0000-4000-8000-000000000001";
const signedMediaUrl = `https://media.example.test/${mediaId}?signature=test`;
const mediaPath = `/api/v1/articles/${articleId}/media`;

function paragraphDoc(text = "Первый абзац черновика", schemaVersion = 1) {
  return {
    type: "doc",
    attrs: { schemaVersion },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: "b_aaaaaaaa01" },
        content: [{ type: "text", text }],
      },
    ],
  };
}

function figureDoc() {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "figure",
        attrs: { blockId: "b_aaaaaaaa02" },
        content: [
          { type: "image", attrs: { mediaId, alt: "Схема" } },
          {
            type: "figcaption",
            attrs: { blockId: "b_aaaaaaaa03" },
            content: [{ type: "text", text: "Подпись к схеме" }],
          },
        ],
      },
    ],
  };
}

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function stubArticleResponses({
  canEdit = true,
  doc = paragraphDoc(),
  media = [],
}: {
  canEdit?: boolean;
  doc?: unknown;
  media?: components["schemas"]["Media"][];
} = {}) {
  const fetchMock = vi.fn(async (input: Request) => {
    const path = new URL(input.url).pathname;
    if (path === `/api/v1/articles/${articleId}`) {
      return jsonResponse(200, {
        id: articleId,
        title: "Материал для проверки",
        office: { id: "office-1", name: "Тестовая редакция" },
        canEdit,
      });
    }
    if (path === `/api/v1/articles/${articleId}/draft`) {
      return jsonResponse(200, { articleId, revision: 3, doc, dirty: false });
    }
    if (path === mediaPath) {
      return jsonResponse(200, media);
    }
    return jsonResponse(404, { title: "Не найдено", status: 404 });
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

function renderPage(importWarnings?: string[]) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter
          initialEntries={[
            {
              pathname: `/articles/${articleId}`,
              state: importWarnings ? { importWarnings } : undefined,
            },
          ]}
        >
          <Routes>
            <Route path="/articles/:id" element={<ArticlePage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

function lastUpdateHandler(onSpy: ReturnType<typeof vi.spyOn>): () => void {
  const index = onSpy.mock.calls.findLastIndex(
    ([name]: [unknown, ...unknown[]]) => name === "update",
  );
  expect(index).toBeGreaterThanOrEqual(0);
  return onSpy.mock.calls[index]![1] as () => void;
}

describe("ArticlePage", () => {
  it("renders a paragraph from the working draft", async () => {
    stubArticleResponses();
    renderPage(["Проверьте оформление врезки"]);

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "Материал для проверки" })).toBeInTheDocument();
    expect(screen.getByText("Тестовая редакция")).toBeInTheDocument();
    expect(screen.getByText("Предупреждения импорта")).toBeInTheDocument();
    expect(screen.getByText("Проверьте оформление врезки")).toBeInTheDocument();
  });

  it("shows the read-only note and disables editing when canEdit is false", async () => {
    stubArticleResponses({ canEdit: false });
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(
      screen.getByText("Только чтение: редактировать может текущий исполнитель"),
    ).toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelector(".ProseMirror")).toHaveAttribute("contenteditable", "false");
    });
    const toolbar = screen.getByRole("toolbar", { name: "Форматирование" });
    for (const button of within(toolbar).getAllByRole("button")) {
      expect(button).toBeDisabled();
    }
  });

  it("renders a figure with a signed media URL for a non-assignee", async () => {
    stubArticleResponses({
      canEdit: false,
      doc: figureDoc(),
      media: [{ id: mediaId, url: signedMediaUrl, alt: "Схема" }],
    });
    renderPage();

    const image = await screen.findByRole("img", { name: "Схема" });
    expect(image).toHaveAttribute("src", signedMediaUrl);
    expect(image).toHaveAttribute("alt", "Схема");
    expect(screen.getByText("Подпись к схеме")).toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelector(".ProseMirror")).toHaveAttribute("contenteditable", "false");
    });
  });

  it("shows a placeholder with alt text when the media list is empty", async () => {
    stubArticleResponses({ doc: figureDoc(), media: [] });
    renderPage();

    expect(await screen.findByText("Картинка недоступна")).toBeInTheDocument();
    expect(screen.getByText("Схема")).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: "Схема" })).not.toBeInTheDocument();
  });

  it("refetches media when a signed image URL breaks", async () => {
    const fetchMock = stubArticleResponses({
      doc: figureDoc(),
      media: [{ id: mediaId, url: signedMediaUrl, alt: "Схема" }],
    });
    renderPage();

    const image = await screen.findByRole("img", { name: "Схема" });
    const mediaRequestCount = () =>
      fetchMock.mock.calls.filter(([input]) => new URL(input.url).pathname === mediaPath).length;
    expect(mediaRequestCount()).toBe(1);

    fireEvent.error(image);
    fireEvent.error(image);

    await waitFor(() => {
      expect(mediaRequestCount()).toBe(2);
    });
  });

  it("enables editing when canEdit is true", async () => {
    stubArticleResponses({ canEdit: true });
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(
      screen.queryByText("Только чтение: редактировать может текущий исполнитель"),
    ).not.toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelector(".ProseMirror")).toHaveAttribute("contenteditable", "true");
    });
  });

  it("shows an unsupported-document alert for schema version 2", async () => {
    stubArticleResponses({ doc: paragraphDoc("Новый формат", 2) });
    renderPage();

    expect(await screen.findByText("Текст нельзя открыть в редакторе")).toBeInTheDocument();
    expect(
      screen.getByText(
        /эта версия приложения не поддерживает/,
      ),
    ).toBeInTheDocument();
    expect(screen.getByText("Document schemaVersion must be 1.")).toBeInTheDocument();
    expect(document.querySelector(".ProseMirror")).not.toBeInTheDocument();
  });

  it("autosaves editor updates and displays the saved time", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const baseFetch = stubArticleResponses();
    const fetchMock = vi.fn(async (input: Request) => {
      if (input.method === "PUT") {
        const requestBody = (await input.clone().json()) as { doc: unknown };
        return jsonResponse(200, {
          articleId,
          revision: 4,
          doc: requestBody.doc,
          dirty: true,
          savedAt: "2026-12-15T12:34:56Z",
        });
      }
      return baseFetch(input);
    });
    vi.stubGlobal("fetch", fetchMock);
    const onSpy = vi.spyOn(Editor.prototype, "on");
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    const handleUpdate = lastUpdateHandler(onSpy);

    act(() => handleUpdate());
    expect(screen.getByRole("status")).toHaveTextContent("Сохранение…");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3_000);
    });

    expect(await screen.findByRole("status")).toHaveTextContent(/Сохранено в \d{2}:\d{2}/);
    const put = fetchMock.mock.calls.map(([input]) => input).find((input) => input.method === "PUT");
    expect(await put?.clone().json()).toMatchObject({ revision: 3, doc: paragraphDoc() });
  });

  it("offers conflict recovery and remounts the accepted server version", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const baseFetch = stubArticleResponses({ doc: paragraphDoc("Локальный текст") });
    let draftLoads = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (input.method === "PUT") {
        return jsonResponse(409, {
          status: 409,
          code: "STALE_REVISION",
          title: "Конфликт",
          detail: "Черновик изменён",
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft` && ++draftLoads > 1) {
        return jsonResponse(200, {
          articleId,
          revision: 8,
          doc: paragraphDoc("Серверная версия"),
          dirty: true,
        });
      }
      return baseFetch(input);
    });
    vi.stubGlobal("fetch", fetchMock);
    vi.spyOn(window, "confirm").mockReturnValue(true);
    const onSpy = vi.spyOn(Editor.prototype, "on");
    renderPage();
    expect(await screen.findByText("Локальный текст")).toBeInTheDocument();
    act(() => lastUpdateHandler(onSpy)());
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3_000);
    });

    expect(await screen.findByText("Конфликт изменений")).toBeInTheDocument();
    expect(screen.getByText(/Локальный текст сохранён в редакторе/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Перезаписать" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Загрузить с сервера" }));

    expect(await screen.findByText("Серверная версия")).toBeInTheDocument();
    expect(screen.queryByText("Локальный текст")).not.toBeInTheDocument();
    expect(window.confirm).toHaveBeenCalledOnce();
  });

  it("shows an error alert when the API returns 404", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse(404, {
        title: "Не найдено",
        detail: "Материал с таким идентификатором не найден",
        status: 404,
      }),
    );
    vi.stubGlobal("fetch", fetchMock);
    renderPage();

    expect(await screen.findByText("Не удалось загрузить материал")).toBeInTheDocument();
    expect(screen.getByText("Материал с таким идентификатором не найден")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Повторить" })).toBeInTheDocument();
  });
});
