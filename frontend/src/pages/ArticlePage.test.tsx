// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor } from "@tiptap/core";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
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

function versionSummary(overrides: Record<string, unknown> = {}) {
  return {
    id: "v-1",
    number: 2,
    reason: "manual",
    authorKind: "human",
    comment: "Комментарий",
    committedBy: { membershipId: "m-1", fullName: "Иван Тестов" },
    createdAt: "2026-12-15T10:00:00Z",
    hash: "h1",
    ...overrides,
  };
}

function defaultMe(overrides: Partial<components["schemas"]["Me"]> = {}) {
  return {
    id: "00000000-0000-4000-8000-000000000901",
    username: "author",
    memberships: [
      {
        id: "00000000-0000-4000-8000-000000000902",
        office: { id: "office-1", name: "Тестовая редакция" },
        role: "author" as const,
        active: true,
      },
    ],
    ...overrides,
  };
}

function panelResponse(overrides: Record<string, unknown> = {}) {
  return {
    articleId,
    state: "draft",
    currentAction: "write",
    assignee: { membershipId: "m-1", fullName: "Иван Тестов" },
    buttons: [{ action: "submit", label: "Отправить на проверку", enabled: true }],
    blockers: [],
    ...overrides,
  };
}

const findingsPath = `/api/v1/articles/${articleId}/findings`;
const runsPath = `/api/v1/articles/${articleId}/runs`;
const sourcesPath = `/api/v1/articles/${articleId}/sources`;
const outlinePath = `/api/v1/articles/${articleId}/outline`;

function sampleFinding(
  overrides: Partial<components["schemas"]["Finding"]> & Pick<components["schemas"]["Finding"], "id" | "title">,
): components["schemas"]["Finding"] {
  const text = "Первый абзац черновика";
  return {
    type: "typography",
    severity: "mandatory",
    status: "open",
    explanation: "Тестовое замечание",
    autoFix: false,
    anchors: [
      {
        versionId: "00000000-0000-4000-8000-0000000000a2",
        blockId: "b_aaaaaaaa01",
        start: 7,
        end: 13,
        quote: text.slice(7, 13),
        prefix: text.slice(0, 7),
        suffix: text.slice(13),
        status: "exact",
      },
    ],
    ...overrides,
  };
}

function stubArticleResponses({
  canEdit = true,
  state,
  source,
  requirementsText,
  doc = paragraphDoc(),
  media = [],
  versions = [],
  versionDoc = paragraphDoc("Текст версии"),
  panel = panelResponse(),
  findings = [] as components["schemas"]["Finding"][],
  sources = [] as components["schemas"]["SourceDocument"][],
  outline = { revision: 0, items: [] } as components["schemas"]["Outline"],
  chat = [] as components["schemas"]["ChatMessage"][],
  me = defaultMe(),
}: {
  canEdit?: boolean;
  state?: components["schemas"]["ArticleState"];
  source?: components["schemas"]["ArticleSource"];
  requirementsText?: string | null;
  doc?: unknown;
  media?: components["schemas"]["Media"][];
  versions?: unknown[];
  versionDoc?: unknown;
  panel?: unknown;
  findings?: components["schemas"]["Finding"][];
  sources?: components["schemas"]["SourceDocument"][];
  outline?: components["schemas"]["Outline"];
  chat?: components["schemas"]["ChatMessage"][];
  me?: components["schemas"]["Me"];
} = {}) {
  const fetchMock = vi.fn(async (input: Request) => {
    const path = new URL(input.url).pathname;
    if (path === `/api/v1/articles/${articleId}`) {
      return jsonResponse(200, {
        id: articleId,
        title: "Материал для проверки",
        office: { id: "office-1", name: "Тестовая редакция" },
        ...(state ? { state } : {}),
        ...(source ? { source } : {}),
        ...(requirementsText !== undefined ? { requirementsText } : {}),
        ...(state === "draft"
          ? { author: { membershipId: "00000000-0000-4000-8000-000000000902", displayName: "Автор" } }
          : {}),
        canEdit,
      });
    }
    if (path === `/api/v1/articles/${articleId}/draft`) {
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
      return jsonResponse(200, { articleId, revision: 3, doc, dirty: false });
    }
    if (path === `/api/v1/articles/${articleId}/panel`) {
      return jsonResponse(200, panel);
    }
    if (path === findingsPath) {
      return jsonResponse(200, findings);
    }
    if (path === sourcesPath) {
      return jsonResponse(200, sources);
    }
    if (path === outlinePath) {
      return jsonResponse(200, outline);
    }
    if (path === `/api/v1/articles/${articleId}/chat`) {
      if (input.method === "POST") {
        const body = await input.clone().json();
        return jsonResponse(202, {
          id: "00000000-0000-4000-8000-000000000301",
          authorKind: "human",
          text: body.text,
          at: "2026-01-01T10:00:00Z",
          ...(body.blockRefs ? { blockRefs: body.blockRefs } : {}),
          ...(body.findingRefs ? { findingRefs: body.findingRefs } : {}),
        });
      }
      return jsonResponse(200, chat);
    }
    if (path === "/api/v1/me") {
      return jsonResponse(200, me);
    }
    if (path === runsPath && input.method === "GET") {
      return jsonResponse(200, []);
    }
    if (path === mediaPath) {
      return jsonResponse(200, media);
    }
    if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
      return jsonResponse(200, versions);
    }
    if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
      const body = (await input.clone().json()) as { comment?: string };
      return jsonResponse(201, versionSummary({ number: 3, comment: body.comment ?? null }));
    }
    if (path.startsWith("/api/v1/versions/")) {
      return jsonResponse(200, { ...versionSummary(), doc: versionDoc });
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
  it("shows writer assignment layout without the text editor when state is assignment", async () => {
    stubArticleResponses({
      state: "assignment",
      source: "writer",
      requirementsText: "Напишите обзор рынка",
      doc: paragraphDoc(""),
      panel: panelResponse({ state: "assignment", currentAction: "write", buttons: [] }),
    });
    renderPage();

    expect(await screen.findByRole("tab", { name: "Писатель" })).toBeInTheDocument();
    expect(screen.queryByRole("tab", { name: "Текст" })).not.toBeInTheDocument();
    expect(screen.getByTestId("writer-assignment-panel")).toBeInTheDocument();
    expect(screen.getByText("Напишите обзор рынка")).toBeInTheDocument();
    expect(screen.getByTestId("writer-sources-panel")).toBeInTheDocument();
    expect(await screen.findByTestId("writer-sources-empty")).toHaveTextContent("Источников пока нет");
    expect(await screen.findByTestId("writer-outline-panel")).toBeInTheDocument();
    expect(await screen.findByTestId("writer-outline-empty")).toHaveTextContent(
      "План пока не составлен",
    );
    expect(await screen.findByTestId("writer-chat-panel")).toBeInTheDocument();
    expect(await screen.findByTestId("writer-chat-empty")).toHaveTextContent("Сообщений пока нет");
    expect(document.querySelector(".ProseMirror")).toBeNull();
    expect(screen.queryByText("Первый абзац черновика")).not.toBeInTheDocument();
  });

  it("shows take-over in the assignment shell when the panel exposes it", async () => {
    stubArticleResponses({
      state: "assignment",
      source: "writer",
      doc: paragraphDoc(""),
      panel: panelResponse({
        state: "assignment",
        currentAction: "write",
        buttons: [{ action: "take-over", label: "Напишу сам", enabled: true }],
      }),
    });
    renderPage();

    expect(await screen.findByRole("button", { name: "Напишу сам" })).toBeInTheDocument();
    expect(screen.getByTestId("writer-draft-button")).toBeInTheDocument();
  });

  it("shows the text tab for a writer article in draft state", async () => {
    stubArticleResponses({
      state: "draft",
      source: "writer",
      requirementsText: "Тема материала",
    });
    renderPage();

    expect(await screen.findByRole("tab", { name: "Текст" })).toBeInTheDocument();
    const mainTabList = screen.getAllByRole("tablist")[0]!;
    expect(within(mainTabList).queryByRole("tab", { name: "Писатель" })).not.toBeInTheDocument();
    expect(screen.getByTestId("writer-workspace-tab")).toBeInTheDocument();
    expect(screen.getByText("Первый абзац черновика")).toBeInTheDocument();
  });

  it("opens writer chat from the inner workspace tab for a draft writer article", async () => {
    const user = userEvent.setup();
    stubArticleResponses({
      state: "draft",
      source: "writer",
    });
    renderPage();

    await screen.findByTestId("writer-workspace-tab");
    await user.click(screen.getByTestId("writer-workspace-tab"));
    expect(await screen.findByTestId("writer-chat-panel")).toBeInTheDocument();
    expect(await screen.findByTestId("writer-chat-empty")).toBeInTheDocument();
  });

  it("renders a paragraph from the working draft", async () => {
    stubArticleResponses();
    renderPage(["Проверьте оформление врезки"]);

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { level: 2, name: "Материал для проверки" }),
    ).toBeInTheDocument();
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
    expect(screen.getByText(/эта версия приложения не поддерживает/)).toBeInTheDocument();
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
    const put = fetchMock.mock.calls
      .map(([input]) => input)
      .find((input) => input.method === "PUT");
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

  it("commits a version with comment and refreshes the list", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const versions = [versionSummary({ id: "v-2", number: 2, comment: "Старый" })];
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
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
        return jsonResponse(200, { articleId, revision: 3, doc: paragraphDoc(), dirty: false });
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, versions);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
        const body = (await input.clone().json()) as { comment?: string };
        versions.unshift(versionSummary({ id: "v-3", number: 3, comment: body.comment ?? null }));
        return jsonResponse(
          201,
          versionSummary({ id: "v-3", number: 3, comment: body.comment ?? null }),
        );
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    act(() => lastUpdateHandler(onSpy)());

    fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
    fireEvent.change(await screen.findByLabelText("Комментарий к версии"), {
      target: { value: "Перед редактурой" },
    });
    const dialog = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Зафиксировать" }));

    await screen.findByText("Версия 3 зафиксирована");
    const put = fetchMock.mock.calls
      .map(([input]) => input)
      .find((input) => input.method === "PUT");
    expect(await put?.clone().json()).toMatchObject({ revision: 3 });
    const post = fetchMock.mock.calls
      .map(([input]) => input)
      .find(
        (input) => input.method === "POST" && new URL(input.url).pathname.endsWith("/versions"),
      );
    expect(await post?.clone().json()).toEqual({ comment: "Перед редактурой" });

    fireEvent.click(screen.getByRole("tab", { name: "Версии" }));
    expect(await screen.findByText("Перед редактурой")).toBeInTheDocument();
    expect(screen.getAllByText(/Версия 3/).length).toBeGreaterThan(0);
  });

  it("omits empty comment and blocks commit when flush fails", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const onSpy = vi.spyOn(Editor.prototype, "on");
    let failPut = false;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        if (input.method === "PUT") {
          if (failPut) {
            return jsonResponse(409, {
              status: 409,
              code: "STALE_REVISION",
              title: "Конфликт",
              detail: "Черновик изменён",
            });
          }
          const requestBody = (await input.clone().json()) as { doc: unknown };
          return jsonResponse(200, {
            articleId,
            revision: 4,
            doc: requestBody.doc,
            dirty: true,
            savedAt: "2026-12-15T12:34:56Z",
          });
        }
        return jsonResponse(200, { articleId, revision: 3, doc: paragraphDoc(), dirty: false });
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
        return jsonResponse(201, versionSummary({ number: 1, comment: null }));
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
    const dialog = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Зафиксировать" }));
    await screen.findByText("Версия 1 зафиксирована");
    const post = fetchMock.mock.calls
      .map(([input]) => input)
      .find(
        (input) => input.method === "POST" && new URL(input.url).pathname.endsWith("/versions"),
      );
    expect(await post?.clone().json()).toEqual({});

    act(() => lastUpdateHandler(onSpy)());
    failPut = true;
    fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
    const dialog2 = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
    fireEvent.click(within(dialog2).getByRole("button", { name: "Зафиксировать" }));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(await screen.findByText("Сначала сохраните черновик")).toBeInTheDocument();
    const posts = fetchMock.mock.calls.filter(
      ([input]) => input.method === "POST" && new URL(input.url).pathname.endsWith("/versions"),
    );
    expect(posts).toHaveLength(1);
  });

  it("shows 409 message and hides commit for non-assignee", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        return jsonResponse(200, { articleId, revision: 3, doc: paragraphDoc(), dirty: false });
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
        return jsonResponse(409, {
          status: 409,
          title: "Конфликт",
          detail: "Версия уже создаётся",
        });
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const view = renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
    const dialog = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Зафиксировать" }));
    expect(await screen.findByText("Версия уже создаётся")).toBeInTheDocument();

    stubArticleResponses({ canEdit: false });
    view.unmount();
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Зафиксировать версию" })).not.toBeInTheDocument();
  });

  it("shows both handover directions in the versions list", async () => {
    const anna = { membershipId: "m-anna", userId: "u-anna", fullName: "Анна", role: "author" };
    const masha = { membershipId: "m-masha", userId: "u-masha", fullName: "Маша", role: "editor" };
    stubArticleResponses({
      versions: [
        versionSummary({
          id: "v-1",
          number: 1,
          reason: "handover",
          comment: null,
          handoverFrom: anna,
          handoverTo: masha,
        }),
        versionSummary({
          id: "v-2",
          number: 2,
          reason: "handover",
          comment: "Доработать",
          handoverFrom: masha,
          handoverTo: anna,
        }),
      ],
    });
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Версии" }));

    expect(await screen.findByText("Анна → Маша")).toBeInTheDocument();
    expect(screen.getByText("Маша → Анна")).toBeInTheDocument();
  });

  it("does not show handover direction for a manual version", async () => {
    stubArticleResponses({
      versions: [
        versionSummary({
          id: "v-1",
          number: 1,
          reason: "manual",
          handoverFrom: null,
          handoverTo: null,
        }),
      ],
    });
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Версии" }));

    expect(await screen.findByText("Версия 1")).toBeInTheDocument();
    expect(screen.queryByText(/→/)).not.toBeInTheDocument();
  });

  it("renders versions and opens a selected version read-only", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        return jsonResponse(200, {
          articleId,
          revision: 3,
          doc: paragraphDoc("Черновик"),
          dirty: false,
        });
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, [
          versionSummary({
            id: "v-1",
            number: 1,
            reason: "handover",
            authorKind: "agent",
            comment: "Первый",
            committedBy: null,
          }),
          versionSummary({
            id: "v-2",
            number: 2,
            reason: "manual",
            authorKind: "human",
            comment: "Второй",
          }),
        ]);
      }
      if (path === "/api/v1/versions/v-2") {
        return jsonResponse(200, {
          ...versionSummary({ id: "v-2", number: 2, comment: "Второй" }),
          doc: paragraphDoc("Текст зафиксированной версии"),
        });
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();
    expect(await screen.findByText("Черновик")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Версии" }));
    expect((await screen.findAllByText(/Версия 2/)).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/Версия 1/).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/вручную/).length).toBeGreaterThan(0);
    expect(screen.getByText(/при передаче/)).toBeInTheDocument();
    expect(screen.getByText(/человек/)).toBeInTheDocument();
    expect(screen.getByText(/агент/)).toBeInTheDocument();
    expect(screen.getByTestId("version-agent-badge-1")).toHaveTextContent("Агент");

    const openButtons = screen.getAllByRole("button", { name: "Открыть" });
    fireEvent.click(openButtons[0]!);
    expect(await screen.findByText("Версия 2 (только чтение)")).toBeInTheDocument();
    expect(await screen.findByText("Текст зафиксированной версии")).toBeInTheDocument();
    await waitFor(() => {
      const editors = Array.from(document.querySelectorAll(".ProseMirror"));
      const readOnly = editors.filter((node) => node.getAttribute("contenteditable") === "false");
      expect(readOnly.length).toBeGreaterThan(0);
    });
  });

  it("compares two selected versions and requests diff endpoint", async () => {
    const fromVersionDoc = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_same0000001" },
          content: [{ type: "text", text: "Общий" }],
        },
        {
          type: "paragraph",
          attrs: { blockId: "b_old00000001" },
          content: [{ type: "text", text: "Старый" }],
        },
      ],
    };
    const toVersionDoc = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_same0000001" },
          content: [{ type: "text", text: "Общий" }],
        },
        {
          type: "paragraph",
          attrs: { blockId: "b_new00000001" },
          content: [{ type: "text", text: "Новый" }],
        },
      ],
    };

    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        return jsonResponse(200, {
          articleId,
          revision: 3,
          doc: paragraphDoc("Черновик"),
          dirty: false,
        });
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, [
          versionSummary({ id: "v-1", number: 1, comment: "Первая" }),
          versionSummary({ id: "v-2", number: 2, comment: "Вторая" }),
          versionSummary({ id: "v-3", number: 3, comment: "Третья" }),
        ]);
      }
      if (path === "/api/v1/versions/v-2/diff/v-3") {
        return jsonResponse(200, {
          from: "v-2",
          to: "v-3",
          blocks: [
            { blockId: "b_same0000001", change: "unchanged" },
            { blockId: "b_old00000001", change: "removed" },
            { blockId: "b_new00000001", change: "added", authorKind: "agent" },
          ],
        });
      }
      if (path === "/api/v1/versions/v-2") {
        return jsonResponse(200, {
          ...versionSummary({ id: "v-2", number: 2 }),
          doc: fromVersionDoc,
        });
      }
      if (path === "/api/v1/versions/v-3") {
        return jsonResponse(200, {
          ...versionSummary({ id: "v-3", number: 3 }),
          doc: toVersionDoc,
        });
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();
    expect(await screen.findByText("Черновик")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Версии" }));
    expect(await screen.findByText("Сравнить версии")).toBeInTheDocument();

    // defaults: Было = previous (v2), Стало = latest (v3)
    const wasSelect = screen.getByRole("combobox", { name: "Было" });
    const becameSelect = screen.getByRole("combobox", { name: "Стало" });
    expect(wasSelect).toHaveValue("Версия 2");
    expect(becameSelect).toHaveValue("Версия 3");

    fireEvent.click(screen.getByRole("button", { name: "Сравнить" }));

    expect(await screen.findByText("Результат сравнения")).toBeInTheDocument();
    expect(screen.getByText("Старый")).toBeInTheDocument();
    expect(screen.getByText("Новый")).toBeInTheDocument();
    expect(screen.getByText("Общий")).toBeInTheDocument();
    expect(screen.getByText("агент")).toBeInTheDocument();

    const diffCall = fetchMock.mock.calls
      .map(([input]) => input as Request)
      .find((input) => new URL(input.url).pathname === "/api/v1/versions/v-2/diff/v-3");
    expect(diffCall).toBeDefined();
  });

  it("refetches findings and shows decided state after accepting a finding", async () => {
    const findingId = "00000000-0000-4000-8000-000000000201";
    const openFinding = sampleFinding({
      id: findingId,
      title: "Открытое для решения",
      status: "open",
    });
    const acceptedFinding = sampleFinding({
      id: findingId,
      title: "Открытое для решения",
      status: "accepted",
      decidedBy: { membershipId: "m-1", fullName: "Автор Тест" },
      decidedAt: "2026-12-15T10:00:00Z",
    });
    let findingsResponses = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
        return jsonResponse(200, { articleId, revision: 3, doc: paragraphDoc(), dirty: false });
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        findingsResponses += 1;
        return jsonResponse(200, findingsResponses === 1 ? [openFinding] : [acceptedFinding]);
      }
      if (path === `/api/v1/findings/${findingId}/decision` && input.method === "POST") {
        return jsonResponse(200, acceptedFinding);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === "/api/v1/me") {
        return jsonResponse(200, defaultMe());
      }
      if (path === mediaPath) {
        return jsonResponse(200, []);
      }
      if (path.startsWith("/api/v1/versions/")) {
        return jsonResponse(200, { ...versionSummary(), doc: paragraphDoc("Текст версии") });
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();

    expect(await screen.findByText("Открытое для решения")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("finding-decision-accept"));

    await waitFor(() => {
      expect(findingsResponses).toBeGreaterThanOrEqual(2);
    });
    await waitFor(() => {
      expect(screen.queryByTestId("finding-decision-accept")).not.toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("switch", { name: "Показать все статусы" }));
    expect(await screen.findByTestId("finding-decided-meta")).toHaveTextContent("Принята");
  });

  it("shows a margin card in work mode when a finding matches the draft", async () => {
    const finding = sampleFinding({
      id: "00000000-0000-4000-8000-000000000201",
      title: "Проверить слово «абзац»",
    });
    stubArticleResponses({ findings: [finding] });
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Работа" })).toBeChecked();
    expect(await screen.findByText("Проверить слово «абзац»")).toBeInTheDocument();
  });

  it("hides margin highlights in read mode", async () => {
    const finding = sampleFinding({
      id: "00000000-0000-4000-8000-000000000201",
      title: "Проверить слово «абзац»",
    });
    stubArticleResponses({ findings: [finding] });
    renderPage();

    expect(await screen.findByText("Проверить слово «абзац»")).toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelectorAll(".finding").length).toBeGreaterThan(0);
    });

    fireEvent.click(screen.getByRole("radio", { name: "Чтение" }));
    expect(screen.queryByText("Проверить слово «абзац»")).not.toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelectorAll(".finding")).toHaveLength(0);
    });
  });

  it("keeps the editor visible when the findings API fails", async () => {
    const baseFetch = stubArticleResponses();
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === findingsPath) {
        return jsonResponse(500, { title: "Ошибка", status: 500 });
      }
      return baseFetch(input);
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(await screen.findByText("Не удалось загрузить замечания")).toBeInTheDocument();
  });

  it("filters accepted findings unless show-all-statuses is enabled", async () => {
    const openFinding = sampleFinding({
      id: "00000000-0000-4000-8000-000000000201",
      title: "Открытое замечание",
      status: "open",
    });
    const acceptedFinding = sampleFinding({
      id: "00000000-0000-4000-8000-000000000202",
      title: "Принятое замечание",
      status: "accepted",
      anchors: [],
      placeNotFound: true,
    });
    stubArticleResponses({ findings: [openFinding, acceptedFinding] });
    renderPage();

    expect(await screen.findByText("Открытое замечание")).toBeInTheDocument();
    expect(screen.queryByText("Принятое замечание")).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("switch", { name: "Показать все статусы" }));
    expect(await screen.findByText("Принятое замечание")).toBeInTheDocument();
  });

  it("refetches findings after a successful version commit", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const versions = [versionSummary({ id: "v-2", number: 2, comment: "Старый" })];
    let findingsLoads = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, {
          id: articleId,
          title: "Материал для проверки",
          office: { id: "office-1", name: "Тестовая редакция" },
          canEdit: true,
        });
      }
      if (path === `/api/v1/articles/${articleId}/draft`) {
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
        return jsonResponse(200, { articleId, revision: 3, doc: paragraphDoc(), dirty: false });
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, panelResponse());
      }
      if (path === findingsPath) {
        findingsLoads += 1;
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === mediaPath) return jsonResponse(200, []);
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
        return jsonResponse(200, versions);
      }
      if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
        const body = (await input.clone().json()) as { comment?: string };
        versions.unshift(versionSummary({ id: "v-3", number: 3, comment: body.comment ?? null }));
        return jsonResponse(
          201,
          versionSummary({ id: "v-3", number: 3, comment: body.comment ?? null }),
        );
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    act(() => lastUpdateHandler(onSpy)());
    await waitFor(() => {
      expect(findingsLoads).toBe(1);
    });

    fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
    fireEvent.change(await screen.findByLabelText("Комментарий к версии"), {
      target: { value: "Перед редактурой" },
    });
    const dialog = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Зафиксировать" }));

    await screen.findByText("Версия 3 зафиксирована");
    await waitFor(() => {
      expect(findingsLoads).toBeGreaterThanOrEqual(2);
    });
  });

  it("renders ChecksPassportPanel when the Проверки tab is selected", async () => {
    stubArticleResponses();
    renderPage();
    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Проверки" }));

    expect(await screen.findByText("Запуск проверок")).toBeInTheDocument();
    expect(screen.getByText("Журнал прогонов")).toBeInTheDocument();
  });

  it("shows the batch auto-fix button when applicable fixes exist for an editor", async () => {
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const text = "Первый абзац черновика";
    const findingOne = sampleFinding({
      id: "00000000-0000-4000-8000-000000000201",
      title: "Автоправка первого слова",
      autoFix: true,
      suggestion: { replace: "параграф" },
    });
    const findingTwo = sampleFinding({
      id: "00000000-0000-4000-8000-000000000202",
      title: "Автоправка второго слова",
      autoFix: true,
      suggestion: { replace: "лист" },
      anchors: [
        {
          versionId: "00000000-0000-4000-8000-0000000000a2",
          blockId: "b_aaaaaaaa01",
          start: 13,
          end: 22,
          quote: text.slice(13, 22),
          prefix: text.slice(0, 13),
          suffix: text.slice(22),
          status: "exact",
        },
      ],
    });
    stubArticleResponses({ canEdit: true, findings: [findingOne, findingTwo] });
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    act(() => lastUpdateHandler(onSpy)());
    expect(await screen.findByTestId("findings-autofix-batch")).toHaveTextContent(
      "Применить все автоправки (2)",
    );
  });

  it("hides auto-fix controls when the user cannot edit", async () => {
    const finding = sampleFinding({
      id: "00000000-0000-4000-8000-000000000201",
      title: "Автоправка",
      autoFix: true,
      suggestion: { replace: "параграф" },
    });
    stubArticleResponses({ canEdit: false, findings: [finding] });
    renderPage();

    expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
    expect(await screen.findByText("Автоправка")).toBeInTheDocument();
    expect(screen.queryByTestId("findings-autofix-batch")).not.toBeInTheDocument();
    expect(screen.queryByTestId("finding-autofix-apply")).not.toBeInTheDocument();
  });
});
