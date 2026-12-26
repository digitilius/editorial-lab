// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { MyActionsPage } from "./MyActionsPage";

const { useMeMock, getMock } = vi.hoisted(() => ({
  useMeMock: vi.fn(),
  getMock: vi.fn(),
}));

vi.mock("../auth", () => ({
  useMe: useMeMock,
}));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock },
}));

function LocationDisplay() {
  const location = useLocation();
  return <div data-testid="location">{location.search}</div>;
}

function renderPage(initialEntry = "/") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialEntry]}>
          <Routes>
            <Route path="/" element={<><MyActionsPage /><LocationDisplay /></>} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

function err(status: number, body: unknown) {
  return {
    data: undefined,
    error: body,
    response: new Response(JSON.stringify(body), {
      status,
      headers: { "Content-Type": "application/problem+json" },
    }),
  };
}

function isoDateLocal(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

const today = new Date();
const yesterday = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1);
const tomorrow = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 1);

const actions = [
  {
    id: "a2",
    subjectType: "ARTICLE",
    subjectId: "art2",
    subjectTitle: "Материал без срока",
    office: { id: "o1", name: "Main" },
    actionType: "self_check",
    createdAt: "2026-10-10T10:00:00Z",
    deadline: null,
  },
  {
    id: "a1",
    subjectType: "ARTICLE",
    subjectId: "art1",
    subjectTitle: "Просроченный материал",
    office: { id: "o1", name: "Main" },
    actionType: "review",
    createdAt: "2026-10-12T10:00:00Z",
    deadline: isoDateLocal(yesterday),
  },
  {
    id: "a3",
    subjectType: "ARTICLE",
    subjectId: "art3",
    subjectTitle: "Материал на завтра",
    office: { id: "o1", name: "Main" },
    actionType: "self_check",
    createdAt: "2026-10-11T10:00:00Z",
    deadline: isoDateLocal(tomorrow),
  },
];

beforeEach(() => {
  useMeMock.mockReturnValue({
    data: {
      memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true }],
    },
  });
});

afterEach(() => {
  vi.clearAllMocks();
});

describe("MyActionsPage", () => {
  it("renders rows sorted by deadline and marks overdue", async () => {
    getMock.mockResolvedValue(ok(actions));

    renderPage();

    expect(await screen.findByText("Просроченный материал")).toBeInTheDocument();
    expect(screen.getByText("Материал без срока")).toBeInTheDocument();
    expect(screen.getByText("Материал на завтра")).toBeInTheDocument();

    const rows = screen.getAllByRole("row");
    expect(rows).toHaveLength(4);
    expect(rows[1]).toHaveTextContent("Просроченный материал");
    expect(rows[1]).toHaveTextContent("просрочено");
    expect(rows[2]).toHaveTextContent("Материал на завтра");
    expect(rows[3]).toHaveTextContent("Материал без срока");

    const link = screen.getByRole("link", { name: "Просроченный материал" });
    expect(link).toHaveAttribute("href", "/articles/art1");
  });

  it("updates URL and request query when state filter changes", async () => {
    getMock.mockResolvedValue(ok([]));

    renderPage();

    await screen.findByText("Действий нет");

    const stateInput = screen.getByRole("combobox", { name: "Состояние" });
    fireEvent.mouseDown(stateInput);
    const option = await screen.findByText("На приёмке");
    fireEvent.click(option);

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("state=review");
    });

    const calls = getMock.mock.calls.map((c) => c[1] as { params?: { query?: Record<string, unknown> } });
    expect(calls.some((c) => c.params?.query?.state === "review")).toBe(true);
  });

  it("shows empty state", async () => {
    getMock.mockResolvedValue(ok([]));
    renderPage();
    expect(await screen.findByText("Действий нет")).toBeInTheDocument();
  });

  it("links DIGEST actions to digest page with badge", async () => {
    getMock.mockResolvedValue(
      ok([
        {
          id: "d-action",
          subjectType: "DIGEST",
          subjectId: "digest-1",
          subjectTitle: "Недельный дайджест",
          office: { id: "o1", name: "Main" },
          actionType: "digest_select",
          createdAt: "2026-10-12T10:00:00Z",
          deadline: isoDateLocal(tomorrow),
        },
      ]),
    );

    renderPage();
    expect(await screen.findByRole("row", { name: /Недельный дайджест/ })).toBeInTheDocument();
    const link = screen.getByRole("link", { name: /Недельный дайджест/ });
    expect(link).toHaveAttribute("href", "/offices/o1/digests/digest-1");
    expect(screen.getByRole("table")).toHaveTextContent("Дайджест");
  });

  it("links GLOSSARY_ENTRY actions to review page with badge", async () => {
    getMock.mockResolvedValue(
      ok([
        {
          id: "g-action",
          subjectType: "GLOSSARY_ENTRY",
          subjectId: "entry-1",
          subjectTitle: "Термин API",
          office: { id: "o1", name: "Main" },
          actionType: "glossary_review",
          createdAt: "2026-10-12T10:00:00Z",
          deadline: null,
        },
      ]),
    );

    renderPage();
    const link = await screen.findByRole("link", { name: /Термин API/ });
    expect(link).toHaveAttribute("href", "/glossary-entries/entry-1/review");
    expect(screen.getByRole("table")).toHaveTextContent("Термин");
  });

  it("renders DIGEST without office as plain text", async () => {
    getMock.mockResolvedValue(
      ok([
        {
          id: "d-action",
          subjectType: "DIGEST",
          subjectId: "digest-1",
          subjectTitle: "Дайджест без редакции",
          office: null,
          actionType: "digest_select",
          createdAt: "2026-10-12T10:00:00Z",
          deadline: null,
        },
      ]),
    );

    renderPage();
    expect(await screen.findByText("Дайджест без редакции")).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Дайджест без редакции" })).not.toBeInTheDocument();
  });

  it("shows error and retries", async () => {
    getMock
      .mockResolvedValueOnce(err(500, { title: "Ошибка", detail: "boom", status: 500 }))
      .mockResolvedValueOnce(ok([]));

    renderPage();

    expect(await screen.findByText("Не удалось загрузить действия")).toBeInTheDocument();
    expect(screen.getByText("boom")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Повторить" }));

    expect(await screen.findByText("Действий нет")).toBeInTheDocument();
    expect(getMock).toHaveBeenCalledTimes(2);
  });
  it("renders ARTICLE and DIGEST actions side by side with their own links", async () => {
    getMock.mockResolvedValue(
      ok([
        {
          id: "a-action",
          subjectType: "ARTICLE",
          subjectId: "art1",
          subjectTitle: "Материал один",
          office: { id: "o1", name: "Main" },
          actionType: "review",
          createdAt: "2026-10-12T10:00:00Z",
          deadline: null,
        },
        {
          id: "d-action",
          subjectType: "DIGEST",
          subjectId: "digest-1",
          subjectTitle: "Недельный дайджест",
          office: { id: "o1", name: "Main" },
          actionType: "digest_select",
          createdAt: "2026-10-12T10:00:00Z",
          deadline: null,
        },
      ]),
    );

    renderPage();
    const articleLink = await screen.findByRole("link", { name: "Материал один" });
    expect(articleLink).toHaveAttribute("href", "/articles/art1");
    const digestLink = screen.getByRole("link", { name: /Недельный дайджест/ });
    expect(digestLink).toHaveAttribute("href", "/offices/o1/digests/digest-1");
    expect(screen.getByText("Отбор для дайджеста")).toBeInTheDocument();
  });
});
