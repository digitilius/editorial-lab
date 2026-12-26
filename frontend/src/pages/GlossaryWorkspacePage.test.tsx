// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { GlossaryWorkspacePage } from "./GlossaryWorkspacePage";

const { getMock } = vi.hoisted(() => ({ getMock: vi.fn() }));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, PATCH: vi.fn(), POST: vi.fn() },
}));

vi.mock("../auth", () => ({
  useMe: () => ({ data: { memberships: [{ office: { id: "o1" }, role: "editor", active: true }] } }),
}));

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

const officeId = "o1";
const path = `/offices/${officeId}/glossary`;

function renderPage(search = "") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[`${path}${search}`]}>
          <Routes>
            <Route path="/offices/:officeId/glossary" element={<GlossaryWorkspacePage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("GlossaryWorkspacePage", () => {
  it("renders table and shows decision card when row selected", async () => {
    getMock.mockImplementation(async (url: string) => {
      if (url === "/offices/{id}/dictionaries") {
        return ok([{ id: "d1", kind: "glossary", name: "G", isDefault: true }]);
      }
      if (url === "/offices/{id}/dictionaries/{d}/entries") {
        return ok([
          { id: "e1", term: "API", preferred: "АПИ", status: "PENDING_REVIEW" },
        ]);
      }
      if (url === "/glossary-entries/{entryId}") {
        return ok({
          officeId,
          dictionaryId: "d1",
          entry: { id: "e1", term: "API", status: "PENDING_REVIEW" },
          actionPanel: { entryId: "e1", status: "PENDING_REVIEW", buttons: [], blockers: [] },
          directDecisionAllowed: true,
        });
      }
      return ok([]);
    });

    renderPage();
    expect(await screen.findByText("API")).toBeInTheDocument();
    fireEvent.click(screen.getByText("API"));

    await waitFor(() => {
      expect(screen.getByTestId("glossary-decision-card")).toBeInTheDocument();
    });
  });
});