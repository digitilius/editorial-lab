// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import { FatalError, type SseEvent } from "./liveEvents";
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

function StateHarness() {
  const s = useLiveEvents();
  return <span>{s}</span>;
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

  it("invalidates actions and articles on the first open", async () => {
    let onOpen: ((wasReconnect: boolean) => void) | undefined;
    connectLiveEventsMock.mockImplementation(
      async (options: { onOpen?: (wasReconnect: boolean) => void }) => {
        onOpen = options.onOpen;
        return;
      },
    );

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const spy = vi.spyOn(queryClient, "invalidateQueries");

    render(
      <QueryClientProvider client={queryClient}>
        <Harness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(connectLiveEventsMock).toHaveBeenCalledTimes(1));
    onOpen?.(false);

    await waitFor(() => {
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.actionsAll });
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.articlesAll });
    });
  });

  it("invalidates actions and articles after a reconnect", async () => {
    let onOpen: ((wasReconnect: boolean) => void) | undefined;
    connectLiveEventsMock.mockImplementation(
      async (options: { onOpen?: (wasReconnect: boolean) => void }) => {
        onOpen = options.onOpen;
        return;
      },
    );

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const spy = vi.spyOn(queryClient, "invalidateQueries");

    render(
      <QueryClientProvider client={queryClient}>
        <Harness />
      </QueryClientProvider>,
    );

    await waitFor(() => expect(connectLiveEventsMock).toHaveBeenCalledTimes(1));
    onOpen?.(true);

    await waitFor(() => {
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.actionsAll });
      expect(spy).toHaveBeenCalledWith({ queryKey: queryKeys.articlesAll });
    });
  });

  it("turns offline when the stream ends with FatalError", async () => {
    connectLiveEventsMock.mockRejectedValue(new FatalError("unauthorized"));

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    render(
      <QueryClientProvider client={queryClient}>
        <StateHarness />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(screen.getByText("offline")).toBeInTheDocument();
    });
  });
});
