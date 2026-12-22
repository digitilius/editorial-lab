// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { VersionsPanel } from "./VersionsPanel";

const articleId = "00000000-0000-4000-8000-000000000135";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("VersionsPanel", () => {
  it("shows agent badge and model on agent versions", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        const path = new URL(input.url).pathname;
        if (path === `/api/v1/articles/${articleId}/versions`) {
          return jsonResponse(200, [
            {
              id: "v-1",
              number: 1,
              reason: "manual",
              authorKind: "agent",
              model: "gpt-test",
              createdAt: "2026-12-15T10:00:00Z",
            },
            {
              id: "v-2",
              number: 2,
              reason: "manual",
              authorKind: "human",
              createdAt: "2026-12-16T10:00:00Z",
            },
          ]);
        }
        return jsonResponse(404, { status: 404 });
      }),
    );

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <VersionsPanel articleId={articleId} />
        </QueryClientProvider>
      </MantineProvider>,
    );

    expect(await screen.findByTestId("version-agent-badge-1")).toHaveTextContent("Агент");
    expect(screen.getByText("Модель: gpt-test")).toBeInTheDocument();
    expect(screen.queryByTestId("version-agent-badge-2")).not.toBeInTheDocument();
  });
});