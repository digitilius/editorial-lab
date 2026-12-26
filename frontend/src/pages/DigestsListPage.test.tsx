// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { DigestsListPage } from "./DigestsListPage";

const { useMeMock, getMock, postMock } = vi.hoisted(() => ({
  useMeMock: vi.fn(),
  getMock: vi.fn(),
  postMock: vi.fn(),
}));

vi.mock("../auth", () => ({
  useMe: useMeMock,
}));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, POST: postMock },
}));

const navigateMock = vi.fn();
vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal<typeof import("react-router-dom")>();
  return { ...actual, useNavigate: () => navigateMock };
});

function LocationDisplay() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname}</div>;
}

function renderPage(path = "/offices/o1/digests") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route
              path="/offices/:officeId/digests"
              element={
                <>
                  <DigestsListPage />
                  <LocationDisplay />
                </>
              }
            />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

function created<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 201 }) };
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

const digestRow = {
  id: "d1",
  status: "SELECTION",
  periodStart: "2026-12-01T00:00:00Z",
  periodEnd: "2026-12-07T00:00:00Z",
  createdAt: "2026-12-08T12:00:00Z",
};

beforeEach(() => {
  navigateMock.mockReset();
});

afterEach(() => {
  vi.clearAllMocks();
});

describe("DigestsListPage", () => {
  it("lists digests with labels and open links", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([digestRow]));

    renderPage();

    expect(await screen.findByText("Отбор")).toBeInTheDocument();
    const link = screen.getByRole("link", { name: "Открыть" });
    expect(link).toHaveAttribute("href", "/offices/o1/digests/d1");
  });

  it("navigates when office changes", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [
          { id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true },
          { id: "m2", office: { id: "o2", name: "Second" }, role: "author", active: true },
        ],
      },
    });
    getMock.mockResolvedValue(ok([]));

    renderPage();

    await screen.findByText("Дайджестов нет");
    const officeInput = screen.getByRole("combobox", { name: "Редакция" });
    fireEvent.mouseDown(officeInput);
    fireEvent.click(await screen.findByText("Second"));

    await waitFor(() => {
      expect(navigateMock).toHaveBeenCalledWith("/offices/o2/digests");
    });
  });

  it("shows start button for editor and navigates on create", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "editor", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([]));
    postMock.mockResolvedValue(created({ id: "new-digest", createdAt: "2026-12-09T00:00:00Z" }));

    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Собрать дайджест" }));

    await waitFor(() => {
      expect(postMock).toHaveBeenCalled();
      expect(navigateMock).toHaveBeenCalledWith("/offices/o1/digests/new-digest");
    });
  });

  it("hides start button for author", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([]));

    renderPage();

    await screen.findByText("Дайджестов нет");
    expect(screen.queryByRole("button", { name: "Собрать дайджест" })).not.toBeInTheDocument();
  });

  it("shows start errors", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "editor", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([]));
    postMock.mockResolvedValue(err(409, { status: 409, title: "Conflict", detail: "busy" }));

    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Собрать дайджест" }));
    expect(await screen.findByText(/Дайджест уже запущен/)).toBeInTheDocument();
  });

  it("shows list error and retries", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true }],
      },
    });
    getMock
      .mockResolvedValueOnce(err(403, { status: 403, title: "Forbidden", detail: "denied" }))
      .mockResolvedValueOnce(ok([]));

    renderPage();

    expect(await screen.findByText(/Недостаточно прав/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Повторить" }));
    await screen.findByText("Дайджестов нет");
    expect(getMock).toHaveBeenCalledTimes(2);
  });

  it("shows empty state", async () => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([]));

    renderPage();
    expect(await screen.findByText("Дайджестов нет")).toBeInTheDocument();
  });

  it("shows no offices message", async () => {
    useMeMock.mockReturnValue({ data: { memberships: [] } });
    renderPage();
    expect(await screen.findByText("Нет доступных редакций")).toBeInTheDocument();
  });
  it.each([
    [403, /Недостаточно прав/],
    [422, /no process/],
    [503, /Движок процессов недоступен/],
  ])("shows start error for %s", async (status, pattern) => {
    useMeMock.mockReturnValue({
      data: {
        memberships: [{ id: "m1", office: { id: "o1", name: "Main" }, role: "editor", active: true }],
      },
    });
    getMock.mockResolvedValue(ok([]));
    postMock.mockResolvedValue(err(status, { status, title: "Error", detail: "no process" }));

    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Собрать дайджест" }));
    expect(await screen.findByText(pattern)).toBeInTheDocument();
    expect(navigateMock).not.toHaveBeenCalled();
  });

  it("does not show the no-offices message while the profile is loading", async () => {
    useMeMock.mockReturnValue({ data: undefined, isPending: true });
    renderPage();
    expect(screen.queryByText("Нет доступных редакций")).not.toBeInTheDocument();
    expect(screen.getByLabelText("Загрузка")).toBeInTheDocument();
  });
});
