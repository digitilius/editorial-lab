// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { GlossaryDecisionCard } from "./GlossaryDecisionCard";

type GlossaryEntryDetail = components["schemas"]["GlossaryEntryDetail"];

const { getMock, patchMock, postMock, useMeMock } = vi.hoisted(() => ({
  getMock: vi.fn(),
  patchMock: vi.fn(),
  postMock: vi.fn(),
  useMeMock: vi.fn(),
}));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, PATCH: patchMock, POST: postMock },
}));

vi.mock("../auth", () => ({
  useMe: useMeMock,
}));

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

function detail(overrides: Partial<GlossaryEntryDetail> = {}): GlossaryEntryDetail {
  return {
    officeId: "o1",
    dictionaryId: "d1",
    entry: {
      id: "e1",
      term: "Term",
      preferred: "Термин",
      status: "PENDING_REVIEW",
      variants: ["вариант"],
    },
    actionPanel: {
      entryId: "e1",
      status: "PENDING_REVIEW",
      buttons: [
        { action: "approve", label: "Утвердить", enabled: false },
        { action: "reject", label: "Отклонить", enabled: false },
      ],
      blockers: [],
    },
    directDecisionAllowed: true,
    ...overrides,
  };
}

function renderCard() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <GlossaryDecisionCard entryId="e1" />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("GlossaryDecisionCard", () => {
  it("submits direct glossary decision when allowed", async () => {
    useMeMock.mockReturnValue({
      data: { memberships: [{ office: { id: "o1" }, role: "editor", active: true }] },
    });
    getMock.mockResolvedValue(ok(detail()));
    postMock.mockResolvedValue(ok({ id: "dec1", entryId: "e1", decision: "approve", decidedAt: "2026-01-01" }));

    renderCard();
    expect(await screen.findByTestId("glossary-decision-card")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Утвердить" }));

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith("/offices/{id}/glossary-decisions", expect.any(Object));
    });
  });

  it("uses BPMN action when panel button enabled", async () => {
    useMeMock.mockReturnValue({
      data: { memberships: [{ office: { id: "o1" }, role: "editor", active: true }] },
    });
    getMock.mockResolvedValue(
      ok(
        detail({
          directDecisionAllowed: false,
          actionPanel: {
            entryId: "e1",
            status: "PENDING_REVIEW",
            buttons: [
              { action: "approve", label: "Утвердить", enabled: true },
              { action: "reject", label: "Отклонить", enabled: true },
            ],
            blockers: [],
          },
        }),
      ),
    );
    postMock.mockResolvedValue(
      ok({
        entryId: "e1",
        status: "APPROVED",
        buttons: [],
        blockers: [],
      }),
    );

    renderCard();
    await screen.findByTestId("glossary-decision-card");
    fireEvent.click(screen.getByRole("button", { name: "Утвердить" }));

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith("/glossary-entries/{entryId}/actions/{action}", expect.any(Object));
    });
  });
});