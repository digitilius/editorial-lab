// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import { FindingDecisionControls } from "./FindingDecisionControls";
import { FindingsBatchBar } from "./FindingsBatchBar";
import type { Finding } from "./findingsApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const findingId = "00000000-0000-4000-8000-000000000201";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, body: string) =>
  new Response(body, {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

function openFinding(overrides: Partial<Finding> = {}): Finding {
  return {
    id: findingId,
    type: "typography",
    severity: "mandatory",
    status: "open",
    title: "Тестовое замечание",
    explanation: "Пояснение",
    autoFix: false,
    anchors: [],
    ...overrides,
  };
}

function renderControls(
  finding: Finding,
  canRemember = false,
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <FindingDecisionControls articleId={articleId} finding={finding} canRemember={canRemember} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("FindingDecisionControls", () => {
  it("posts accept for an open finding and invalidates findings cache", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === `/api/v1/findings/${findingId}/decision` && input.method === "POST") {
        expect(await input.clone().json()).toEqual({ decision: "accept", remember: false });
        return jsonResponse(200, openFinding({ status: "accepted" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    renderControls(openFinding(), false, queryClient);
    fireEvent.click(screen.getByTestId("finding-decision-accept"));

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalled();
    });
    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.findingsAll(articleId) });
    });
  });

  it("includes comment on reject", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        expect(await input.clone().json()).toEqual({
          decision: "reject",
          remember: false,
          comment: "Не согласен",
        });
        return jsonResponse(200, openFinding({ status: "rejected" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderControls(openFinding());
    fireEvent.change(screen.getByPlaceholderText("Комментарий к решению"), {
      target: { value: "Не согласен" },
    });
    fireEvent.click(screen.getByTestId("finding-decision-reject"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("posts withdraw", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        expect(await input.clone().json()).toEqual({ decision: "withdraw", remember: false });
        return jsonResponse(200, openFinding({ status: "withdrawn" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderControls(openFinding());
    fireEvent.click(screen.getByTestId("finding-decision-withdraw"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("hides remember checkbox when canRemember is false", () => {
    renderControls(openFinding(), false);
    expect(screen.queryByTestId("finding-decision-remember")).not.toBeInTheDocument();
  });

  it("sends remember true only on reject when checkbox is checked", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        expect(await input.clone().json()).toEqual({ decision: "reject", remember: true });
        return jsonResponse(200, openFinding({ status: "rejected" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderControls(openFinding(), true);
    fireEvent.click(screen.getByTestId("finding-decision-remember"));
    fireEvent.click(screen.getByTestId("finding-decision-reject"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("shows API error on 409 conflict", async () => {
    const detail = "Замечание уже закрыто";
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        return problemResponse(409, JSON.stringify({ title: "Конфликт", status: 409, detail }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderControls(openFinding());
    fireEvent.click(screen.getByTestId("finding-decision-accept"));

    expect(await screen.findByText(detail)).toBeInTheDocument();
  });

  it("shows decided metadata without action buttons", () => {
    const decided = openFinding({
      status: "accepted",
      decidedBy: { membershipId: "m-1", fullName: "Редактор Иван" } as components["schemas"]["MemberRef"],
      decidedAt: "2026-12-15T10:00:00Z",
      decisionComment: "Исправлено",
    });
    renderControls(decided);

    expect(screen.getByTestId("finding-decided-meta")).toHaveTextContent("Принята");
    expect(screen.getByTestId("finding-decided-meta")).toHaveTextContent("Редактор Иван");
    expect(screen.getByText("Исправлено")).toBeInTheDocument();
    expect(screen.queryByTestId("finding-decision-accept")).not.toBeInTheDocument();
  });
});

describe("FindingsBatchBar", () => {
  it("posts batch decisions and clears selection", async () => {
    const ids = ["f-1", "f-2"];
    const onClearSelection = vi.fn();
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === "/api/v1/findings/decisions" && input.method === "POST") {
        expect(await input.clone().json()).toEqual({
          findingIds: ids,
          decision: { decision: "accept", remember: false },
        });
        return jsonResponse(200, []);
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <FindingsBatchBar
            articleId={articleId}
            selectedIds={ids}
            canRemember={false}
            onClearSelection={onClearSelection}
          />
        </QueryClientProvider>
      </MantineProvider>,
    );

    fireEvent.click(screen.getByTestId("findings-batch-accept"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.findingsAll(articleId) });
    });
    await waitFor(() => expect(onClearSelection).toHaveBeenCalled());
  });

  it("shows batch remember checkbox when canRemember is true", () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <FindingsBatchBar
            articleId={articleId}
            selectedIds={["f-1"]}
            canRemember
            onClearSelection={() => undefined}
          />
        </QueryClientProvider>
      </MantineProvider>,
    );

    expect(screen.getByTestId("findings-batch-remember")).toBeInTheDocument();
  });
});