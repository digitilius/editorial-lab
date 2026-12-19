// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import { FindingDiscussionThread } from "./FindingDiscussionThread";

const findingId = "00000000-0000-4000-8000-000000000201";
const rootId = "00000000-0000-4000-8000-000000000301";
const replyId = "00000000-0000-4000-8000-000000000302";

type Discussion = components["schemas"]["Discussion"];

const authorA: components["schemas"]["MemberRef"] = {
  membershipId: "00000000-0000-4000-8000-000000000011",
  fullName: "Автор А",
};
const authorB: components["schemas"]["MemberRef"] = {
  membershipId: "00000000-0000-4000-8000-000000000012",
  fullName: "Автор Б",
};

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function renderThread(queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })) {
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <FindingDiscussionThread findingId={findingId} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("FindingDiscussionThread", () => {
  it("does not load discussion until expanded", async () => {
    const fetchMock = vi.fn(async () => jsonResponse(404, { status: 404 }));
    vi.stubGlobal("fetch", fetchMock);

    renderThread();
    expect(fetchMock).not.toHaveBeenCalled();

    fireEvent.click(screen.getByTestId("discussion-toggle"));
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("renders threaded messages after expand", async () => {
    const messages: Discussion[] = [
      { id: rootId, author: authorA, text: "Корневое", at: "2026-01-01T10:00:00Z" },
      {
        id: replyId,
        author: authorB,
        text: "Ответ",
        parent: rootId,
        at: "2026-01-01T11:00:00Z",
      },
    ];

    const fetchMock = vi.fn(async (input: Request) => {
      if (
        new URL(input.url).pathname === `/api/v1/findings/${findingId}/discussion` &&
        input.method === "GET"
      ) {
        return jsonResponse(200, messages);
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderThread();
    fireEvent.click(screen.getByTestId("discussion-toggle"));

    await waitFor(() => {
      expect(screen.getByTestId(`discussion-message-${rootId}`)).toBeInTheDocument();
    });
    expect(screen.getByText("В ответ на Автор А")).toBeInTheDocument();
    expect(screen.getByTestId(`discussion-message-${replyId}`)).toBeInTheDocument();
  });

  it("posts a root message and invalidates discussion cache", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/findings/${findingId}/discussion` && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === `/api/v1/findings/${findingId}/discussion` && input.method === "POST") {
        expect(await input.clone().json()).toEqual({ text: "Новое сообщение" });
        return jsonResponse(201, {
          id: rootId,
          author: authorA,
          text: "Новое сообщение",
          at: "2026-01-01T12:00:00Z",
        });
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");
    renderThread(queryClient);

    fireEvent.click(screen.getByTestId("discussion-toggle"));
    await waitFor(() => expect(screen.getByTestId("discussion-send")).toBeInTheDocument());

    fireEvent.change(screen.getByPlaceholderText("Сообщение"), { target: { value: "Новое сообщение" } });
    fireEvent.click(screen.getByTestId("discussion-send"));

    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.discussion(findingId) });
    });
  });

  it("posts a reply with parent id", async () => {
    const messages: Discussion[] = [
      { id: rootId, author: authorA, text: "Корневое", at: "2026-01-01T10:00:00Z" },
    ];

    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/findings/${findingId}/discussion` && input.method === "GET") {
        return jsonResponse(200, messages);
      }
      if (path === `/api/v1/findings/${findingId}/discussion` && input.method === "POST") {
        expect(await input.clone().json()).toEqual({ text: "Ответное", parent: rootId });
        return jsonResponse(201, {
          id: replyId,
          author: authorB,
          text: "Ответное",
          parent: rootId,
          at: "2026-01-01T11:30:00Z",
        });
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderThread();
    fireEvent.click(screen.getByTestId("discussion-toggle"));
    await waitFor(() => screen.getByTestId(`discussion-reply-${rootId}`));

    fireEvent.click(screen.getByTestId(`discussion-reply-${rootId}`));
    fireEvent.change(screen.getByPlaceholderText("Сообщение"), { target: { value: "Ответное" } });
    fireEvent.click(screen.getByTestId("discussion-send"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });
});