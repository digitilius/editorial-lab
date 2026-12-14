// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import type { SseEvent } from "./liveEvents";
import { useLiveEvents } from "./useLiveEvents";

const { connectLiveEventsMock } = vi.hoisted(() => ({
  connectLiveEventsMock: vi.fn(),
}));

vi.mock("./liveEvents", async () => {
  const actual = await vi.importActual<typeof import("./liveEvents")>("./liveEvents");
  return {
    ...actual,
    connectLiveEvents: connectLiveEventsMock,
  };
});

vi.mock("../auth/oauth", () => ({
  getValidAccessToken: vi.fn(async () => "token"),
  recoverAccessToken: vi.fn(async () => null),
}));

function Harness() {
  useLiveEvents();
  return null;
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("useLiveEvents", () => {
  it("invalidates actions on action.created", async () => {
    let onEvent: ((e: SseEvent) => void) | undefined;
    connectLiveEventsMock.mockImplementation(async (options: { onEvent: (e: SseEvent) => void }) => {
      onEvent = options.onEvent;
      return;
    });

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const spy = vi.spyOn(queryClient, "invalidateQueries");

    render(
      <QueryClientProvider client={queryClient}>
        <Harness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(connectLiveEventsMock).toHaveBeenCalledTimes(1));
    onEvent?.({ type: "action.created", actionId: "a1" });

    await waitFor(() => {
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.actionsAll });
    });
  });

  it("invalidates actions, articles and article on article.changed", async () => {
    let onEvent: ((e: SseEvent) => void) | undefined;
    connectLiveEventsMock.mockImplementation(async (options: { onEvent: (e: SseEvent) => void }) => {
      onEvent = options.onEvent;
      return;
    });

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const spy = vi.spyOn(queryClient, "invalidateQueries");

    render(
      <QueryClientProvider client={queryClient}>
        <Harness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(connectLiveEventsMock).toHaveBeenCalledTimes(1));
    onEvent?.({ type: "article.changed", articleId: "art-9" });

    await waitFor(() => {
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.actionsAll });
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.articlesAll });
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.article("art-9") });
    });
  });
});
