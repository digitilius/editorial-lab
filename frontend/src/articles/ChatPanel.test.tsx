// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { fromDocument, getTextEditorExtensions } from "../editor";
import { queryKeys } from "../api/queryKeys";
import { applyChatDelta, applyChatMessage, resetChatStoreForTests } from "./chatStore";
import { ChatPanel, type ChatPanelProps } from "./ChatPanel";
import type { WriterAttachedSelection } from "./writerSelection";
import { Editor, type JSONContent } from "@tiptap/core";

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

const editors: Editor[] = [];

function renderPanel(
  props: Partial<ChatPanelProps> | QueryClient = {},
  queryClient?: QueryClient,
) {
  const panelProps = props instanceof QueryClient ? {} : props;
  const client =
    props instanceof QueryClient
      ? props
      : (queryClient ?? new QueryClient({ defaultOptions: { queries: { retry: false } } }));
  return render(
    <MantineProvider>
      <QueryClientProvider client={client}>
        <ChatPanel articleId={articleId} {...panelProps} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function createTestEditor(text: string, blockId = "b_aaaaaaaa01"): Editor {
  const doc: JSONContent = {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "paragraph",
        attrs: { blockId },
        content: [{ type: "text", text }],
      },
    ],
  };
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content: fromDocument(doc),
    editable: true,
  });
  editors.push(editor);
  return editor;
}

function agentMessageWithProposal(
  id: string,
  quote: string,
  replacementPlain: string,
  status: components["schemas"]["ProposalStatus"] | null = "open",
): components["schemas"]["ChatMessage"] {
  return {
    id,
    authorKind: "agent",
    text: "Предлагаю правку",
    at: "2026-01-01T10:01:00Z",
    proposalStatus: status,
    proposedChange: {
      anchors: [
        {
          versionId: "00000000-0000-4000-8000-000000000099",
          blockId: "b_aaaaaaaa01",
          start: quote.length > 0 ? 0 : 0,
          end: quote.length,
          quote,
          status: "exact",
        },
      ],
      replacement: {
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_repl000001" },
            content: replacementPlain
              ? [{ type: "text", text: replacementPlain }]
              : [],
          },
        ],
      } as components["schemas"]["document.schema"],
    },
  };
}

afterEach(() => {
  for (const editor of editors.splice(0)) {
    editor.destroy();
  }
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

  it("sends blockRefs after rewrite prefill", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === chatPath && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toEqual({
          text: "Перепиши выделенный фрагмент",
          blockRefs: ["b_aaaaaaaa01"],
        });
        return jsonResponse(202, humanMessage("h-rewrite", body.text));
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const editor = createTestEditor("Фрагмент для переписывания");
    const attached: WriterAttachedSelection = {
      blockRefs: ["b_aaaaaaaa01"],
      quote: "Фрагмент",
      anchor: null,
    };

    const user = userEvent.setup();
    renderPanel({ editor, attachedSelection: attached, onClearAttachedSelection: vi.fn() });
    await screen.findByTestId("writer-chat-empty");
    await user.click(screen.getByTestId("writer-chat-rewrite"));
    await user.click(screen.getByTestId("writer-chat-send"));
    await screen.findByTestId("writer-chat-message-h-rewrite");
  });

  it("sends outbound fix-findings body with findingRefs", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === chatPath && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toEqual({
          text: "Исправь эти находки",
          findingRefs: ["f-1", "f-2"],
        });
        return jsonResponse(202, humanMessage("h-fix", body.text));
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderPanel({
      outboundRequest: {
        key: 1,
        body: { text: "Исправь эти находки", findingRefs: ["f-1", "f-2"] },
      },
    });
    await screen.findByTestId("writer-chat-message-h-fix");
  });

  it("renders open proposal with accept and reject controls", async () => {
    const editorText = "Текст KRaft в абзаце";
    const editor = createTestEditor(editorText);
    const proposalMsg = agentMessageWithProposal("a-prop", "KRaft", "CRAFT");
    proposalMsg.proposedChange!.anchors[0]!.start = editorText.indexOf("KRaft");
    proposalMsg.proposedChange!.anchors[0]!.end =
      proposalMsg.proposedChange!.anchors[0]!.start + "KRaft".length;
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, [proposalMsg]);
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );
    renderPanel({ editor });
    expect(await screen.findByTestId("writer-proposal-accept-a-prop")).toBeInTheDocument();
    expect(screen.getByTestId("writer-proposal-reject-a-prop")).toBeInTheDocument();
    expect(screen.getByText(/Было:/)).toHaveTextContent("KRaft");
    expect(screen.getByText(/Станет:/)).toHaveTextContent("CRAFT");
  });

  it("applies proposal in the editor before calling decide accept", async () => {
    const message = agentMessageWithProposal("a-order", "KRaft", "CRAFT");
    message.proposedChange!.anchors[0]!.start = "Текст KRaft в абзаце".indexOf("KRaft");
    message.proposedChange!.anchors[0]!.end =
      message.proposedChange!.anchors[0]!.start + "KRaft".length;

    const decidePath = `/api/v1/chat/a-order/proposal/accept`;
    const events: string[] = [];

    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, [message]);
      }
      if (path === decidePath && input.method === "POST") {
        events.push("decide");
        return jsonResponse(200, { ...message, proposalStatus: "accepted" });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const editor = createTestEditor("Текст KRaft в абзаце");
    const user = userEvent.setup();
    renderPanel({ editor });
    await screen.findByTestId("writer-proposal-accept-a-order");
    await user.click(screen.getByTestId("writer-proposal-accept-a-order"));

    await waitFor(() => expect(events).toEqual(["decide"]));
    expect(editor.state.doc.textContent).toContain("CRAFT");
    expect(editor.state.doc.textContent).not.toContain("KRaft");
  });

  it("does not call decide when anchor cannot be applied", async () => {
    const message = agentMessageWithProposal("a-blocked", "KRaft", "CRAFT");
    message.proposedChange!.anchors[0]!.start = 0;
    message.proposedChange!.anchors[0]!.end = "KRaft".length;

    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, [message]);
      }
      if (path.startsWith("/api/v1/chat/") && path.includes("/proposal/")) {
        throw new Error("decide should not be called");
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const editor = createTestEditor("Другой текст без совпадения");
    renderPanel({ editor });
    const accept = await screen.findByTestId("writer-proposal-accept-a-blocked");
    expect(accept).toBeDisabled();
    expect(screen.getByTestId("writer-proposal-accept-blocked")).toBeInTheDocument();
  });

  it("calls only reject endpoint on reject", async () => {
    const message = agentMessageWithProposal("a-rej", "old", "new");
    message.proposedChange!.anchors[0]!.start = 0;
    message.proposedChange!.anchors[0]!.end = 3;
    message.proposedChange!.anchors[0]!.quote = "old";

    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === chatPath && input.method === "GET") {
        return jsonResponse(200, [message]);
      }
      if (path === `/api/v1/chat/a-rej/proposal/reject` && input.method === "POST") {
        return jsonResponse(200, { ...message, proposalStatus: "rejected" });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const editor = createTestEditor("old text");
    const user = userEvent.setup();
    renderPanel({ editor });
    await user.click(await screen.findByTestId("writer-proposal-reject-a-rej"));
    await waitFor(() => {
      expect(fetchMock.mock.calls.some((call) => {
        const req = call[0] as Request;
        return new URL(req.url).pathname.endsWith("/proposal/reject");
      })).toBe(true);
    });
    expect(editor.state.doc.textContent).toBe("old text");
  });

  it("shows accepted and rejected labels without buttons", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === chatPath && input.method === "GET") {
          return jsonResponse(200, [
            agentMessageWithProposal("a-ok", "x", "y", "accepted"),
            agentMessageWithProposal("a-no", "x", "y", "rejected"),
          ]);
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel({ editor: createTestEditor("x text") });
    await screen.findByTestId("writer-chat-proposal-a-ok");
    expect(screen.getByText("Принято")).toBeInTheDocument();
    expect(screen.getByText("Отклонено")).toBeInTheDocument();
    expect(screen.queryByTestId("writer-proposal-accept-a-ok")).not.toBeInTheDocument();
  });
});