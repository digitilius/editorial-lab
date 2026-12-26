// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { ArticlePage } from "./ArticlePage";

const articleId = "00000000-0000-4000-8000-000000000135";
const originalUrl = "https://example.com/original-article";
const longOriginal = `${"Original paragraph. ".repeat(20)}End.`;

function paragraphDoc(text = "Перевод текста") {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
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

function defaultMe(): components["schemas"]["Me"] {
  return {
    id: "00000000-0000-4000-8000-000000000901",
    username: "editor",
    memberships: [
      {
        id: "00000000-0000-4000-8000-000000000902",
        office: { id: "office-1", name: "Тестовая редакция" },
        role: "editor" as const,
        active: true,
      },
    ],
  };
}

function translationPanel() {
  return {
    articleId,
    state: "review",
    currentAction: "tProofread",
    assignee: { membershipId: "m-1", fullName: "Редактор" },
    buttons: [
      { action: "approve", label: "К выпуску", enabled: true },
      { action: "return", label: "На доработку", enabled: true, requiresReason: false },
    ],
    blockers: [],
  };
}

function stubTranslationPage({
  translationMode = "full" as components["schemas"]["TranslationMode"],
  sources,
  sourcesFail = false,
  panel = translationPanel(),
}: {
  translationMode?: components["schemas"]["TranslationMode"];
  sources?: components["schemas"]["SourceDocument"][];
  sourcesFail?: boolean;
  panel?: unknown;
} = {}) {
  const defaultSources: components["schemas"]["SourceDocument"][] = [
    {
      id: "00000000-0000-4000-8000-000000000401",
      kind: "url",
      title: "Example",
      url: originalUrl,
      text: longOriginal,
      textPreview: longOriginal.slice(0, 200),
      addedAt: "2026-12-15T10:00:00Z",
      addedBy: { membershipId: "m-1", fullName: "Автор" },
    },
  ];

  const actionPosts: { action: string; body: unknown }[] = [];

  const fetchMock = vi.fn(async (input: Request) => {
    const path = new URL(input.url).pathname;
  if (path === `/api/v1/articles/${articleId}`) {
      return jsonResponse(200, {
        id: articleId,
        title: "Материал перевода",
        office: { id: "office-1", name: "Тестовая редакция" },
        state: "review",
        author: { membershipId: "m-1", fullName: "Автор" },
        translationMode,
        canEdit: true,
        workingDraftDirty: false,
      });
    }
    if (path === `/api/v1/articles/${articleId}/draft`) {
      return jsonResponse(200, { articleId, revision: 1, doc: paragraphDoc(), dirty: false });
    }
    if (path === `/api/v1/articles/${articleId}/panel`) {
      return jsonResponse(200, panel);
    }
    if (path === `/api/v1/articles/${articleId}/findings`) {
      return jsonResponse(200, []);
    }
    if (path === `/api/v1/articles/${articleId}/sources`) {
      if (sourcesFail) {
        return jsonResponse(500, { title: "Ошибка", status: 500 });
      }
      return jsonResponse(200, sources ?? defaultSources);
    }
    if (path === `/api/v1/articles/${articleId}/runs` && input.method === "GET") {
      return jsonResponse(200, []);
    }
    if (path === "/api/v1/me") {
      return jsonResponse(200, defaultMe());
    }
    if (path.match(/\/api\/v1\/articles\/[^/]+\/actions\//) && input.method === "POST") {
      const action = path.split("/").pop() ?? "";
      const body = await input.clone().json();
      actionPosts.push({ action, body });
      return jsonResponse(200, panel);
    }
    return jsonResponse(404, { title: "Не найдено", status: 404 });
  });

  vi.stubGlobal("fetch", fetchMock);
  return { fetchMock, actionPosts };
}

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[`/articles/${articleId}`]}>
          <Routes>
            <Route path="/articles/:id" element={<ArticlePage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function mockWideViewport() {
  vi.spyOn(window, "matchMedia").mockImplementation((query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  }));
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("Translation review UI", () => {
  it("renders three columns with original text, editor and action panel in the header area of the rail", async () => {
    mockWideViewport();
    stubTranslationPage();
    renderPage();

    const originalColumn = await screen.findByTestId("translation-original-column");
    expect(
      await within(originalColumn).findByText(/Original paragraph\./),
    ).toBeInTheDocument();
    expect(screen.getByTestId("findings-layout")).toBeInTheDocument();
    expect(screen.getByText("Перевод текста")).toBeInTheDocument();

    const link = screen.getByRole("link", { name: "Открыть оригинал" });
    expect(link).toHaveAttribute("href", originalUrl);
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
    expect(screen.getByText("Полный перевод")).toBeInTheDocument();

    const approve = screen.getByRole("button", { name: "К выпуску" });
    expect(approve).toBeInTheDocument();
    const rail = screen.getByTestId("translation-review-rail");
    expect(within(rail).getByRole("button", { name: "К выпуску" })).toBeInTheDocument();
    expect(within(rail).getByRole("button", { name: "На доработку" })).toBeInTheDocument();
    expect(within(originalColumn).queryByRole("button", { name: "К выпуску" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Отправить на проверку" })).not.toBeInTheDocument();
  });

  it("shows summary badge for summary translation mode", async () => {
    mockWideViewport();
    stubTranslationPage({ translationMode: "summary" });
    renderPage();
    expect(await screen.findByText("Конспект")).toBeInTheDocument();
  });

  it("toggles the original column visibility", async () => {
    const user = userEvent.setup();
    mockWideViewport();
    stubTranslationPage();
    renderPage();

    const column = await screen.findByTestId("translation-original-column");
    await user.click(within(column).getByTestId("translation-original-toggle"));
    expect(screen.queryByTestId("translation-original-column")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Показать оригинал" }));
    expect(screen.getByTestId("translation-original-column")).toBeInTheDocument();
  });

  it("shows loading then empty state when original text is missing", async () => {
    mockWideViewport();
    stubTranslationPage({
      sources: [
        {
          id: "00000000-0000-4000-8000-000000000402",
          kind: "url",
          title: "Example",
          url: originalUrl,
          text: "",
          addedAt: "2026-12-15T10:00:00Z",
          addedBy: { membershipId: "m-1", fullName: "Автор" },
        },
      ],
    });
    renderPage();

    expect(await screen.findByTestId("translation-original-empty")).toHaveTextContent(
      "Текст оригинала пока не извлечён.",
    );
  });

  it("shows a loading state while the original is being fetched", async () => {
    mockWideViewport();
    stubTranslationPage();
    const baseFetch = globalThis.fetch as unknown as (input: Request) => Promise<Response>;
    let release: () => void = () => {};
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === `/api/v1/articles/${articleId}/sources`) {
          await gate;
        }
        return baseFetch(input);
      }),
    );
    renderPage();

    expect(await screen.findByText("Загрузка текста оригинала…")).toBeInTheDocument();
    release();
    const originalColumn = await screen.findByTestId("translation-original-column");
    expect(await within(originalColumn).findByText(/Original paragraph\./)).toBeInTheDocument();
  });

  it("shows error state when sources fail", async () => {
    mockWideViewport();
    stubTranslationPage({ sourcesFail: true });
    renderPage();
    expect(await screen.findByText("Не удалось загрузить оригинал")).toBeInTheDocument();
    expect(screen.getByTestId("findings-layout")).toBeInTheDocument();
  });

  it("posts approve and return-with-reason actions from the translation layout", async () => {
    const user = userEvent.setup();
    mockWideViewport();
    const { actionPosts } = stubTranslationPage();
    renderPage();

    await user.click(await screen.findByRole("button", { name: "К выпуску" }));
    const approveDialog = await screen.findByRole("dialog", { name: "К выпуску" });
    await user.click(within(approveDialog).getByRole("button", { name: "Подтвердить" }));
    await waitFor(() => expect(actionPosts).toHaveLength(1));
    expect(actionPosts[0]?.action).toBe("approve");

    await user.click(screen.getByRole("button", { name: "На доработку" }));
    const returnDialog = await screen.findByRole("dialog", { name: "На доработку" });
    const comment = within(returnDialog).getByLabelText(/комментарий/i);
    await user.type(comment, "Нужны правки");
    await user.click(within(returnDialog).getByRole("button", { name: "Подтвердить" }));
    await waitFor(() => expect(actionPosts).toHaveLength(2));
    expect(actionPosts[1]).toMatchObject({
      action: "return",
      body: expect.objectContaining({ comment: "Нужны правки" }),
    });
  });

  it("keeps the regular two-column layout without original column or duplicated panel", async () => {
    mockWideViewport();
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Обычный материал",
          office: { id: "office-1", name: "Тестовая редакция" },
          state: "draft",
          author: { membershipId: "m-1", fullName: "Автор" },
          source: "paste",
          canEdit: true,
          workingDraftDirty: false,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        return jsonResponse(200, { articleId, revision: 1, doc: paragraphDoc(), dirty: false });
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, {
          articleId,
          state: "draft",
          currentAction: "write",
          assignee: { membershipId: "m-1", fullName: "Автор" },
          buttons: [{ action: "submit", label: "Отправить на проверку", enabled: true }],
          blockers: [],
        });
      }
      if (path === `/api/v1/articles/${articleId}/findings`) {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/runs`) {
        return jsonResponse(200, []);
      }
      if (path === "/api/v1/me") {
        return jsonResponse(200, defaultMe());
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();

    expect(await screen.findByTestId("findings-layout")).toBeInTheDocument();
    expect(screen.queryByTestId("translation-original-column")).not.toBeInTheDocument();
    expect(await screen.findByRole("button", { name: "Отправить на проверку" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "К выпуску" })).not.toBeInTheDocument();
  });
});