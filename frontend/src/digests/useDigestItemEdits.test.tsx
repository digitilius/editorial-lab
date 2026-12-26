// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { DIGEST_AUTOSAVE_DEBOUNCE_MS, useDigestItemEdits } from "./useDigestItemEdits";

type Digest = components["schemas"]["Digest"];

const { patchMock } = vi.hoisted(() => ({
  patchMock: vi.fn(),
}));

vi.mock("../api/client", () => ({
  apiClient: { PATCH: patchMock },
}));

const officeId = "o1";
const digestId = "d1";

function makeDigest(overrides: Partial<Digest> = {}): Digest {
  return {
    id: digestId,
    status: "SELECTION",
    items: [
      {
        id: "item-1",
        title: "Заголовок",
        sourceUrl: "https://example.com/a",
        selected: false,
      },
    ],
    ...overrides,
  };
}

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
}

const baseDigest = makeDigest();

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
});

afterEach(() => {
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe("useDigestItemEdits", () => {
  it("marks dirty and debounces PATCH", async () => {
    patchMock.mockResolvedValue(
      ok(
        makeDigest({
          items: [
            {
              id: "item-1",
              title: "Заголовок",
              selected: true,
              translationMode: "full",
            },
          ],
        }),
      ),
    );

    const onServerDigest = vi.fn();
    const { result } = renderHook(
      ({ digest }) =>
        useDigestItemEdits({
          officeId,
          digestId,
          digest,
          enabled: true,
          onServerDigest,
        }),
      { wrapper, initialProps: { digest: baseDigest } },
    );

    act(() => result.current.setItemSelected("item-1", true));
    expect(result.current.hasDirty).toBe(true);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(DIGEST_AUTOSAVE_DEBOUNCE_MS);
    });

    await waitFor(() => expect(patchMock).toHaveBeenCalledTimes(1));
    const body = patchMock.mock.calls[0]![1] as { body: { items: unknown[] } };
    expect(body.body.items[0]).toMatchObject({ id: "item-1", selected: true, translationMode: "full" });
  });

  it("flush sends pending changes", async () => {
    patchMock.mockResolvedValue(
      ok(
        makeDigest({
          items: [{ id: "item-1", title: "Заголовок", selected: true, translationMode: "summary" }],
        }),
      ),
    );

    const { result } = renderHook(
      ({ digest }) =>
        useDigestItemEdits({
          officeId,
          digestId,
          digest,
          enabled: true,
          onServerDigest: vi.fn(),
        }),
      { wrapper, initialProps: { digest: baseDigest } },
    );

    act(() => {
      result.current.setItemSelected("item-1", true);
      result.current.setItemMode("item-1", "summary");
    });

    let flushed = false;
    await act(async () => {
      flushed = await result.current.flush();
    });
    expect(flushed).toBe(true);
    expect(patchMock).toHaveBeenCalled();
  });
});