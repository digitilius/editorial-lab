// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { NewArticlePage } from "./NewArticlePage";

vi.mock("../auth/useMe", () => ({
  useMe: () => ({
    data: {
      id: "u1",
      username: "alice",
      defaultOffice: "office-1",
      memberships: [
        { id: "m1", office: { id: "office-1", name: "Main Office" }, role: "author", active: true },
        { id: "m2", office: { id: "office-2", name: "News" }, role: "editor", active: true },
      ],
    },
  }),
}));

function LocationDisplay() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname}</div>;
}

function ArticleRouteStub() {
  const location = useLocation();
  const state = location.state as { importWarnings?: string[] } | null;
  const warnings = state?.importWarnings ?? [];
  return (
    <div>
      <div>Карточка материала появится в следующих задачах</div>
      {warnings.length > 0 && <div>Предупреждения импорта</div>}
      {warnings.map((warning) => (
        <div key={warning}>{warning}</div>
      ))}
    </div>
  );
}

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");
  // applyAccept: false lets a test pick a file the input's accept attribute would hide.
  const user = userEvent.setup({ applyAccept: false });
  const { unmount } = render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/articles/new"]}>
          <LocationDisplay />
          <Routes>
            <Route path="/articles/new" element={<NewArticlePage />} />
            <Route path="/articles/:id" element={<ArticleRouteStub />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
  return { user, invalidateSpy, queryClient, unmount };
}

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("NewArticlePage", () => {
  it("shows client validation messages and does not send requests", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    // Clear prefilled title/office? office preselected from defaultOffice, title empty.
    const title = await screen.findByLabelText(/Название/);
    await user.clear(title);
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Введите название")).toBeInTheDocument();
    expect(await screen.findByText("Вставьте текст")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("paste success navigates to the article and invalidates actions", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(new URL(input.url).pathname).toBe("/api/v1/articles");
      const body = await input.clone().json();
      expect(body).toMatchObject({
        office: "office-1",
        title: "Hello",
        source: "paste",
        text: "Some text",
        textFormat: "plain",
      });
      return jsonResponse(201, { id: "article-99", title: "Hello" });
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user, invalidateSpy } = renderPage();

    await user.type(await screen.findByLabelText(/Название/), "Hello");
    await user.type(screen.getByLabelText(/Текст/), "Some text");
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("/articles/article-99");
    });
    expect(screen.getByText("Карточка материала появится в следующих задачах")).toBeInTheDocument();
    expect(screen.queryByText("Предупреждения импорта")).not.toBeInTheDocument();

    const keys = invalidateSpy.mock.calls.map((call) => (call[0] as { queryKey?: unknown[] }).queryKey);
    expect(keys).toContainEqual(["actions"]);
  });

  it("shows 422 field error under Название", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse(422, {
        title: "Validation failed",
        status: 422,
        errors: [{ pointer: "/title", message: "Слишком короткое название" }],
      }),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.type(await screen.findByLabelText(/Название/), "Hi");
    await user.type(screen.getByLabelText(/Текст/), "Some text");
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Слишком короткое название")).toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent("/articles/new");
  });

  it("shows an error for a non-docx file on upload", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Doc article");

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).toBeTruthy();
    const badFile = new File(["hello"], "notes.txt", { type: "text/plain" });
    await user.upload(fileInput, badFile);

    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Нужен файл .docx")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("shows the warnings of a failed import and creates no article", async () => {
    const fetchMock = vi.fn(async (request: Request) => {
      if (request.url.endsWith("/api/v1/imports")) {
        return jsonResponse(202, { id: "import-2", status: "failed", warnings: ["Файл повреждён"] });
      }
      return jsonResponse(500, {});
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Broken doc");
    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    await user.upload(fileInput, new File(["x"], "broken.docx"));
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Не удалось импортировать файл")).toBeInTheDocument();
    expect(screen.getByText("Файл повреждён")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("upload success creates article from import and shows warnings on the stub page", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports" && input.method === "POST") {
        const form = await input.clone().formData();
        expect(form.get("office")).toBe("office-1");
        expect((form.get("file") as File).name).toBe("story.docx");
        return jsonResponse(202, { id: "import-1", status: "done", warnings: ["Стиль не найден"] });
      }
      if (url.pathname === "/api/v1/articles" && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toMatchObject({
          office: "office-1",
          title: "Doc article",
          source: "upload",
          importId: "import-1",
        });
        return jsonResponse(201, { id: "article-55", title: "Doc article" });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Doc article");

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    const goodFile = new File(["pk"], "story.docx", {
      type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    });
    await user.upload(fileInput, goodFile);

    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("/articles/article-55");
    });
    expect(screen.getByText("Предупреждения импорта")).toBeInTheDocument();
    expect(screen.getByText("Стиль не найден")).toBeInTheDocument();
  });

  it("shows a server error on importId under the file input", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports" && input.method === "POST") {
        return jsonResponse(202, { id: "import-1", status: "done", warnings: [] });
      }
      if (url.pathname === "/api/v1/articles" && input.method === "POST") {
        return jsonResponse(422, {
          title: "Validation failed",
          status: 422,
          errors: [{ pointer: "/importId", message: "Импорт не найден" }],
        });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Doc article");

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    const goodFile = new File(["pk"], "story.docx", {
      type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    });
    await user.upload(fileInput, goodFile);

    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Импорт не найден")).toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent("/articles/new");
  });

  it("does not upload the file again when creating the article is retried", async () => {
    let articlePosts = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports" && input.method === "POST") {
        return jsonResponse(202, { id: "import-1", status: "done", warnings: [] });
      }
      if (url.pathname === "/api/v1/articles" && input.method === "POST") {
        articlePosts += 1;
        if (articlePosts === 1) {
          return jsonResponse(422, {
            title: "Validation failed",
            status: 422,
            errors: [{ pointer: "/title", message: "Слишком короткое" }],
          });
        }
        return jsonResponse(201, { id: "article-7", title: "Hello" });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Doc article");

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    const goodFile = new File(["pk"], "story.docx", {
      type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    });
    await user.upload(fileInput, goodFile);

    await user.click(screen.getByRole("button", { name: "Создать материал" }));
    expect(await screen.findByText("Слишком короткое")).toBeInTheDocument();

    const title = screen.getByLabelText(/Название/);
    await user.clear(title);
    await user.type(title, "Hello fixed");
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("/articles/article-7");
    });

    const calls = fetchMock.mock.calls.map((call) => {
      const req = call[0] as Request;
      return { path: new URL(req.url).pathname, method: req.method };
    });
    expect(calls.filter((c) => c.path === "/api/v1/imports" && c.method === "POST")).toHaveLength(1);
    expect(calls.filter((c) => c.path === "/api/v1/articles" && c.method === "POST")).toHaveLength(2);
  });

  it("renders writer mode without paste or upload inputs", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Поручить писателю"));

    expect(screen.queryByLabelText(/Текст/)).not.toBeInTheDocument();
    expect(document.querySelector('input[type="file"]')).toBeNull();
    expect(screen.getByLabelText(/Название/)).toBeInTheDocument();
    expect(screen.getByLabelText(/Требования/)).toBeInTheDocument();
  });

  it("requires requirements in writer mode and does not send requests", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const { user } = renderPage();

    await user.click(await screen.findByText("Поручить писателю"));
    await user.type(await screen.findByLabelText(/Название/), "Writer article");
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    expect(await screen.findByText("Укажите требования для писателя")).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("writer mode success posts source writer and navigates to the article", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(new URL(input.url).pathname).toBe("/api/v1/articles");
      const body = await input.clone().json();
      expect(body).toMatchObject({
        office: "office-1",
        title: "Agent task",
        source: "writer",
        requirementsText: "Cover the summit",
        textFormat: "plain",
      });
      return jsonResponse(201, { id: "article-writer", title: "Agent task" });
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user, invalidateSpy } = renderPage();

    await user.click(await screen.findByText("Поручить писателю"));
    await user.type(await screen.findByLabelText(/Название/), "Agent task");
    await user.type(screen.getByLabelText(/Требования/), "Cover the summit");
    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("/articles/article-writer");
    });

    const keys = invalidateSpy.mock.calls.map((call) => (call[0] as { queryKey?: unknown[] }).queryKey);
    expect(keys).toContainEqual(["actions"]);
    expect(keys).toContainEqual(["articles"]);
  });

  it("stops the import and does not create an article when the page is left", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const url = new URL(input.url);
      if (url.pathname === "/api/v1/imports" && input.method === "POST") {
        return jsonResponse(202, { id: "import-1", status: "pending", warnings: [] });
      }
      throw new Error(`Unexpected request: ${input.method} ${url.pathname}`);
    });
    vi.stubGlobal("fetch", fetchMock);
    const { user, unmount } = renderPage();

    await user.click(await screen.findByText("Загрузить docx"));
    await user.type(screen.getByLabelText(/Название/), "Doc article");

    const fileInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    const goodFile = new File(["pk"], "story.docx", {
      type: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    });
    await user.upload(fileInput, goodFile);

    await user.click(screen.getByRole("button", { name: "Создать материал" }));

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledTimes(1);
    });

    unmount();
    await new Promise((resolve) => setTimeout(resolve, 1500));

    expect(fetchMock).toHaveBeenCalledTimes(1);
  }, 10000);
});
