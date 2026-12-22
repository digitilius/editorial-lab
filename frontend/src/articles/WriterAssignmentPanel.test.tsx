// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { queryKeys } from "../api/queryKeys";
import { WriterAssignmentPanel } from "./WriterAssignmentPanel";

const articleId = "00000000-0000-4000-8000-000000000135";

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

function article(overrides: Partial<components["schemas"]["Article"]> = {}): components["schemas"]["Article"] {
  return {
    id: articleId,
    title: "Тест",
    office: { id: "office-1", name: "Редакция" },
    state: "assignment",
    source: "writer",
    author: { membershipId: "m-1", fullName: "Автор" },
    workingDraftDirty: false,
    canEdit: true,
    ...overrides,
  };
}

function renderPanel(
  core: (input: Request) => Promise<Response>,
  options?: { writerDraftTiming?: { pollIntervalMs?: number; timeoutMs?: number } },
) {
  const fetchMock = vi.fn(async (input: Request) => {
    const path = new URL(input.url).pathname;
    if (path === `/api/v1/articles/${articleId}/sources`) {
      return jsonResponse(200, []);
    }
    if (path === `/api/v1/articles/${articleId}/outline`) {
      return jsonResponse(200, { revision: 0, items: [] });
    }
    if (path === `/api/v1/articles/${articleId}/chat`) {
      return jsonResponse(200, []);
    }
    return core(input);
  });
  vi.stubGlobal("fetch", fetchMock);
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(queryKeys.article(articleId), article());
  return { fetchMock, ...render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <WriterAssignmentPanel
          article={article()}
          writerDraftTiming={options?.writerDraftTiming}
        />
      </QueryClientProvider>
    </MantineProvider>,
  ) };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("WriterAssignmentPanel", () => {
  it("posts writer draft and shows progress while waiting", async () => {
    const user = userEvent.setup();
    const draftPath = `/api/v1/articles/${articleId}/writer/draft`;
    let articleState: components["schemas"]["ArticleState"] = "assignment";
    const core = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}` && input.method === "GET") {
        return jsonResponse(200, article({ state: articleState }));
      }
      if (path === draftPath && input.method === "POST") {
        return jsonResponse(202, { jobId: "job-1" });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    const { fetchMock } = renderPanel(core, {
      writerDraftTiming: { pollIntervalMs: 30, timeoutMs: 5000 },
    });

    await user.click(screen.getByTestId("writer-draft-button"));

    expect(await screen.findByTestId("writer-draft-progress")).toBeInTheDocument();
    expect(screen.getByText("Агент пишет черновик…")).toBeInTheDocument();
    expect(screen.getByTestId("writer-draft-button")).toBeDisabled();

    await waitFor(() => {
      expect(
        fetchMock.mock.calls.some(
          (call) =>
            new URL((call[0] as Request).url).pathname === draftPath &&
            (call[0] as Request).method === "POST",
        ),
      ).toBe(true);
    });

    articleState = "draft";
    await waitFor(
      () => {
        expect(screen.queryByTestId("writer-draft-progress")).not.toBeInTheDocument();
      },
      { timeout: 3000 },
    );
  });

  it("maps 422 validation to Russian messages", async () => {
    const user = userEvent.setup();
    const core = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}/writer/draft`) {
        return problemResponse(422, {
          title: "Validation",
          status: 422,
          detail: "Outline has no items",
        });
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(core);

    await user.click(screen.getByTestId("writer-draft-button"));
    expect(await screen.findByText("Сначала составьте план")).toBeInTheDocument();
    expect(screen.queryByTestId("writer-draft-progress")).not.toBeInTheDocument();
  });

  it("enters waiting on 409 draft in progress with notice", async () => {
    const user = userEvent.setup();
    const core = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}/writer/draft`) {
        return problemResponse(409, {
          title: "Conflict",
          status: 409,
          detail: "Writer draft already in progress",
        });
      }
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, article({ state: "assignment" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(core, { writerDraftTiming: { pollIntervalMs: 50, timeoutMs: 5000 } });

    await user.click(screen.getByTestId("writer-draft-button"));

    expect(await screen.findByText("Черновик уже пишется")).toBeInTheDocument();
    expect(screen.getByTestId("writer-draft-progress")).toBeInTheDocument();
  });

  it("shows timeout alert and re-enables the button", async () => {
    const user = userEvent.setup();
    const core = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/articles/${articleId}/writer/draft`) {
        return jsonResponse(202, { jobId: "job-1" });
      }
      if (path === `/api/v1/articles/${articleId}`) {
        return jsonResponse(200, article({ state: "assignment" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(core, { writerDraftTiming: { pollIntervalMs: 20, timeoutMs: 80 } });

    await user.click(screen.getByTestId("writer-draft-button"));
    expect(await screen.findByTestId("writer-draft-progress")).toBeInTheDocument();

    expect(
      await screen.findByText(
        "Черновик пока не готов. Если агент не справился, попробуйте ещё раз",
        undefined,
        { timeout: 3000 },
      ),
    ).toBeInTheDocument();
    expect(screen.getByTestId("writer-draft-button")).toBeEnabled();
  });

  it("does not render the take-over button", () => {
    renderPanel(async () => jsonResponse(404, { status: 404 }));
    expect(screen.queryByRole("button", { name: "Напишу сам" })).not.toBeInTheDocument();
  });
});