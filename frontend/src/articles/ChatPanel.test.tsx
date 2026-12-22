// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import { applyChatDelta, applyChatMessage, resetChatStoreForTests } from "./chatStore";
import { ChatPanel } from "./ChatPanel";

const articleId = "00000000-0000-4000-8000-000000000135";
const chatPath = `/api/v1/articles/${articleId}/chat`;
const cancelPath = `/api/v1/articles/${articleId}/chat/cancel`;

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

const emptyResponse = (status: number) => new Response(null, { status });

function humanMessage(id: string, text: string) {
  return { id, authorKind: "human" as const, text, at: "2026-01-01T10:00:00Z" };
}

function agentMessage(id: string, text: string, interrupted = false) {
  return {
    id,
    authorKind: "agent" as const,
    text,
    interrupted,
    at: "2026-01-01T10:01:00Z",
  };
}

function renderPanel(
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <ChatPanel articleId={articleId} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  resetChatStoreForTests();
  vi.restoreAllMocks();
});

describe("ChatPanel", () => {
  it("shows empty state", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, []);
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel();
    expect(await screen.findByTestId("writer-chat-empty")).toHaveTextContent("Сообщений пока нет");
  });

  it("renders chat history with labels", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, [
            humanMessage("h1", "Вопрос"),
            agentMessage("a1", "Ответ"),
          ]);
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel();
    expect(await screen.findByTestId("writer-chat-message-h1")).toHaveTextContent("Вы");
    expect(screen.getByTestId("writer-chat-message-h1")).toHaveTextContent("Вопрос");
    expect(screen.getByTestId("writer-chat-message-a1")).toHaveTextContent("Агент");
    expect(screen.getByTestId("writer-chat-message-a1")).toHaveTextContent("Ответ");
  });

  it("sends a message via POST", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === chatPath && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toEqual({ text: "Привет" });
        return jsonResponse(202, humanMessage("h-new", "Привет"));
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    renderPanel();

    await screen.findByTestId("writer-chat-empty");
    await user.type(screen.getByTestId("writer-chat-composer"), "Привет");
    await user.click(screen.getByTestId("writer-chat-send"));

    expect(await screen.findByTestId("writer-chat-message-h-new")).toHaveTextContent("Привет");
    expect(screen.getByTestId("writer-chat-stop")).toBeInTheDocument();
  });

  it("shows streaming text after deltas", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, []);
        }
        if (new URL(input.url).pathname === chatPath && input.method === "POST") {
          return jsonResponse(202, humanMessage("h1", "Hi"));
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    const user = userEvent.setup();
    renderPanel();
    await screen.findByTestId("writer-chat-empty");
    await user.type(screen.getByTestId("writer-chat-composer"), "Hi");
    await user.click(screen.getByTestId("writer-chat-send"));
    await screen.findByTestId("writer-chat-stop");

    applyChatDelta({
      articleId,
      chatMessageId: "agent-stream",
      seq: 1,
      delta: "He",
    });
    applyChatDelta({
      articleId,
      chatMessageId: "agent-stream",
      seq: 2,
      delta: "llo",
    });

    expect(await screen.findByTestId("writer-chat-streaming")).toHaveTextContent("Hello");
  });

  it("hides streaming bubble after final chat message", async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, [humanMessage("h1", "Hi")]);
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel(queryClient);
    await screen.findByTestId("writer-chat-message-h1");
    applyChatDelta({
      articleId,
      chatMessageId: "a1",
      seq: 1,
      delta: "Ответ",
    });
    expect(screen.getByTestId("writer-chat-streaming")).toBeInTheDocument();

    applyChatMessage({
      articleId,
      message: agentMessage("a1", "Ответ"),
    });
    queryClient.setQueryData(queryKeys.chatAll(articleId), [
      humanMessage("h1", "Hi"),
      agentMessage("a1", "Ответ"),
    ]);

    await waitFor(() => {
      expect(screen.queryByTestId("writer-chat-streaming")).not.toBeInTheDocument();
    });
    expect(invalidateSpy).not.toHaveBeenCalled();
  });

  it("cancels generation via POST cancel", async () => {
    let getLoads = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        getLoads += 1;
        if (getLoads === 1) {
          return jsonResponse(200, [humanMessage("h1", "Q")]);
        }
        return jsonResponse(200, [
          humanMessage("h1", "Q"),
          agentMessage("a1", "Part", true),
        ]);
      }
      if (path === cancelPath && input.method === "POST") {
        return emptyResponse(204);
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    renderPanel();
    await screen.findByTestId("writer-chat-stop");
    applyChatDelta({ articleId, chatMessageId: "a1", seq: 1, delta: "Part" });
    expect(await screen.findByText("Part")).toBeInTheDocument();

    await user.click(screen.getByTestId("writer-chat-stop"));

    await waitFor(() => {
      expect(fetchMock.mock.calls.some((call) => {
        const req = call[0] as Request;
        return new URL(req.url).pathname === cancelPath && req.method === "POST";
      })).toBe(true);
    });
    await waitFor(() => expect(getLoads).toBeGreaterThan(1));
  });

  it("shows 409 busy error on post", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        const path = new URL(input.url).pathname;
        if (path === chatPath && input.method === "GET") {
          return jsonResponse(200, []);
        }
        if (path === chatPath && input.method === "POST") {
          return problemResponse(409, { title: "Conflict", status: 409 });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    const user = userEvent.setup();
    renderPanel();
    await screen.findByTestId("writer-chat-empty");
    await user.type(screen.getByTestId("writer-chat-composer"), "Hi");
    await user.click(screen.getByTestId("writer-chat-send"));

    expect(await screen.findByTestId("writer-chat-error")).toHaveTextContent("Агент уже отвечает");
  });

  it("shows 429 error on post", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        const path = new URL(input.url).pathname;
        if (path === chatPath && input.method === "GET") {
          return jsonResponse(200, []);
        }
        if (path === chatPath && input.method === "POST") {
          return problemResponse(429, { title: "Too many", status: 429 });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    const user = userEvent.setup();
    renderPanel();
    await screen.findByTestId("writer-chat-empty");
    await user.type(screen.getByTestId("writer-chat-composer"), "Hi");
    await user.click(screen.getByTestId("writer-chat-send"));

    expect(await screen.findByTestId("writer-chat-error")).toHaveTextContent(
      "Слишком много запросов",
    );
  });
});