// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ArticlePage } from "./ArticlePage";

const articleId = "00000000-0000-4000-8000-000000000135";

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

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function stubArticleResponses({ canEdit = true, doc = paragraphDoc() }: { canEdit?: boolean; doc?: unknown } = {}) {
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
  vi.restoreAllMocks();
});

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
        "Документ использует неподдерживаемую версию схемы или узел. Показан только для чтения после обновления приложения.",
      ),
    ).toBeInTheDocument();
    expect(screen.getByText("Document schemaVersion must be 1.")).toBeInTheDocument();
    expect(document.querySelector(".ProseMirror")).not.toBeInTheDocument();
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
