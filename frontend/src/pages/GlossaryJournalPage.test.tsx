// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { GlossaryJournalPage } from "./GlossaryJournalPage";

const { getMock } = vi.hoisted(() => ({ getMock: vi.fn() }));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock },
}));

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("GlossaryJournalPage", () => {
  it("lists glossary decisions", async () => {
    getMock.mockImplementation(async (url: string) => {
      if (url === "/offices/{id}/dictionaries") {
        return ok([{ id: "d1", kind: "glossary", name: "G", isDefault: true }]);
      }
      if (url === "/offices/{id}/dictionaries/{d}/entries") {
        return ok([{ id: "e1", term: "API", status: "APPROVED" }]);
      }
      if (url === "/offices/{id}/glossary-decisions") {
        return ok([
          {
            id: "g1",
            entryId: "e1",
            decision: "approve",
            decidedAt: "2026-12-01T12:00:00Z",
            articleId: null,
          },
        ]);
      }
      return ok([]);
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/offices/o1/glossary/journal"]}>
            <Routes>
              <Route path="/offices/:officeId/glossary/journal" element={<GlossaryJournalPage />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );

    expect(await screen.findByText("API")).toBeInTheDocument();
    expect(screen.getByText("Утверждён")).toBeInTheDocument();
  });
});