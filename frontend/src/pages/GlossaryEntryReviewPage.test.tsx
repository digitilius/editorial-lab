// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { GlossaryEntryReviewPage } from "./GlossaryEntryReviewPage";

const { getMock } = vi.hoisted(() => ({ getMock: vi.fn() }));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, POST: vi.fn(), PATCH: vi.fn() },
}));

vi.mock("../auth", () => ({
  useMe: () => ({ data: { memberships: [{ office: { id: "o1" }, role: "editor", active: true }] } }),
}));

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("GlossaryEntryReviewPage", () => {
  it("loads entry detail", async () => {
    getMock.mockImplementation(async (url: string) => {
      if (url === "/glossary-entries/{entryId}") {
        return ok({
          officeId: "o1",
          dictionaryId: "d1",
          entry: { id: "e1", term: "Term", status: "PENDING_REVIEW" },
          actionPanel: { entryId: "e1", status: "PENDING_REVIEW", buttons: [], blockers: [] },
          directDecisionAllowed: true,
        });
      }
      if (url === "/offices/{id}/glossary-decisions") {
        return ok([]);
      }
      return ok([]);
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/glossary-entries/e1/review"]}>
            <Routes>
              <Route path="/glossary-entries/:entryId/review" element={<GlossaryEntryReviewPage />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );

    expect(await screen.findByRole("heading", { level: 2, name: "Term" })).toBeInTheDocument();
    expect(screen.getByTestId("glossary-decision-card")).toBeInTheDocument();
  });
});