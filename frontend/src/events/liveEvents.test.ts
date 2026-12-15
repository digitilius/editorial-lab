// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { connectLiveEvents, type SseEvent } from "./liveEvents";

function sseResponse(chunks: string[], status = 200, contentType = "text/event-stream"): Response {
  const encoder = new TextEncoder();
  let index = 0;
  const stream = new ReadableStream<Uint8Array>({
    pull(controller) {
      if (index < chunks.length) {
        controller.enqueue(encoder.encode(chunks[index++]));
      } else {
        controller.close();
      }
    },
  });
  return new Response(stream, {
    status,
    headers: { "Content-Type": contentType },
  });
}

function jsonResponse(status: number, body = "{}"): Response {
  return new Response(body, { status, headers: { "Content-Type": "application/json" } });
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("connectLiveEvents", () => {
  it("sends Authorization and parses action.created into onEvent", async () => {
    const events: SseEvent[] = [];
    const controller = new AbortController();
    const fetchMock = vi.fn(async () =>
      sseResponse([
        'id: 1\nevent: action.created\ndata: {"type":"action.created","actionId":"a1","articleId":"art1"}\n\n',
      ]),
    );

    await connectLiveEvents({
      signal: controller.signal,
      getAccessToken: async () => "token-1",
      recoverAccessToken: async () => null,
      onEvent: (e) => {
        events.push(e);
        controller.abort();
      },
      fetchImpl: fetchMock,
      retryDelayMs: () => 0,
    });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const init = (fetchMock.mock.calls[0] as unknown[] | undefined)?.[1] as RequestInit | undefined;
    const headers = new Headers(init?.headers);
    expect(headers.get("Authorization")).toBe("Bearer token-1");
    expect(events).toEqual([{ type: "action.created", actionId: "a1", articleId: "art1" }]);
  });

  it("on 401 calls recoverAccessToken with the sent header and reconnects with the new token", async () => {
    const events: SseEvent[] = [];
    const controller = new AbortController();
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse(401))
      .mockResolvedValueOnce(
        sseResponse(['data: {"type":"action.created","actionId":"a2"}\n\n']),
      );

    const retryDelayMs = vi.fn(() => 0);
    const recover = vi.fn(async (failed: string | null) => {
      expect(failed).toBe("Bearer expired");
      return "fresh";
    });

    await connectLiveEvents({
      signal: controller.signal,
      getAccessToken: vi
        .fn<() => Promise<string | null>>()
        .mockResolvedValueOnce("expired")
        .mockResolvedValueOnce("fresh"),
      recoverAccessToken: recover,
      onEvent: (e) => {
        events.push(e);
        controller.abort();
      },
      fetchImpl: fetchMock,
      retryDelayMs,
    });

    expect(recover).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    // A recovered 401 reconnects at once, without the backoff delay.
    expect(retryDelayMs).not.toHaveBeenCalled();
    const secondHeaders = new Headers((fetchMock.mock.calls[1]?.[1] as RequestInit).headers);
    expect(secondHeaders.get("Authorization")).toBe("Bearer fresh");
    expect(events).toHaveLength(1);
  });

  it("stops when recover returns null (no further fetch calls)", async () => {
    const fetchMock = vi.fn(async () => jsonResponse(401));
    const recover = vi.fn(async () => null);
    const onEvent = vi.fn();

    const controller = new AbortController();
    await expect(
      connectLiveEvents({
        signal: controller.signal,
        getAccessToken: async () => "expired",
        recoverAccessToken: recover,
        onEvent,
        fetchImpl: fetchMock,
        retryDelayMs: () => 0,
      }),
    ).rejects.toThrow("unauthorized");

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(recover).toHaveBeenCalledTimes(1);
    expect(onEvent).not.toHaveBeenCalled();
  });

  it("reconnects after server closes and carries fresh token and last-event-id", async () => {
    const events: SseEvent[] = [];
    const controller = new AbortController();
    const getAccessToken = vi
      .fn<() => Promise<string | null>>()
      .mockResolvedValueOnce("token-1")
      .mockResolvedValueOnce("token-2");

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        sseResponse([
          'id: 42\nevent: action.created\ndata: {"type":"action.created","actionId":"a1"}\n\n',
        ]),
      )
      .mockResolvedValueOnce(
        sseResponse(['id: 43\ndata: {"type":"action.created","actionId":"a2"}\n\n']),
      );

    await connectLiveEvents({
      signal: controller.signal,
      getAccessToken,
      recoverAccessToken: async () => null,
      onEvent: (e) => {
        events.push(e);
        if (events.length === 2) controller.abort();
      },
      fetchImpl: fetchMock,
      retryDelayMs: () => 0,
    });

    expect(fetchMock).toHaveBeenCalledTimes(2);
    const secondHeaders = new Headers((fetchMock.mock.calls[1]?.[1] as RequestInit).headers);
    expect(secondHeaders.get("Authorization")).toBe("Bearer token-2");
    expect(secondHeaders.get("last-event-id")).toBe("42");
    expect(events.map((e) => e.actionId)).toEqual(["a1", "a2"]);
  });

  it("ignores malformed data without throwing", async () => {
    const events: SseEvent[] = [];
    const controller = new AbortController();
    const fetchMock = vi.fn(async () =>
      sseResponse([
        'data: {not-json}\n\n',
        'data: {"type":"action.created","actionId":"ok"}\n\n',
      ]),
    );
    await connectLiveEvents({
      signal: controller.signal,
      getAccessToken: async () => "t",
      recoverAccessToken: async () => null,
      onEvent: (e) => {
        events.push(e);
        controller.abort();
      },
      fetchImpl: fetchMock,
      retryDelayMs: () => 0,
    });

    expect(events).toEqual([{ type: "action.created", actionId: "ok" }]);
  });
});
