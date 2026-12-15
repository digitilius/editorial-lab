// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ArticlesPage } from "./ArticlesPage";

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

function renderPage(initialEntry = "/articles") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialEntry]}>
          <Routes>
            <Route path="/articles" element={<><ArticlesPage /><LocationDisplay /></>} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

const page = {
  items: [
    { id: "art1", title: "Первый материал", office: { id: "o1", name: "Main" }, state: "draft" },
    { id: "art2", title: "Второй материал", office: { id: "o1", name: "Main" }, state: "review" },
  ],
  total: 25,
  page: 0,
  size: 20,
};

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

describe("ArticlesPage", () => {
  it("renders items and pagination; page 2 requests page=1", async () => {
    getMock.mockResolvedValue(ok(page));

    renderPage();

    expect(await screen.findByText("Первый материал")).toBeInTheDocument();
    expect(screen.getByText("Второй материал")).toBeInTheDocument();

    const page2 = await screen.findByRole("button", { name: "2" });
    fireEvent.click(page2);

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("page=1");
    });

    const calls = getMock.mock.calls.map((c) => c[1] as { params?: { query?: Record<string, unknown> } });
    expect(calls.some((c) => c.params?.query?.page === 1)).toBe(true);
  });

  it("submits search and requests q", async () => {
    getMock.mockResolvedValue(ok({ items: [], total: 0, page: 0, size: 20 }));

    renderPage();

    await screen.findByText("Материалов нет");

    const input = screen.getByLabelText("Поиск");
    fireEvent.change(input, { target: { value: "kafka" } });
    fireEvent.click(screen.getByRole("button", { name: "Найти" }));

    await waitFor(() => {
      expect(screen.getByTestId("location")).toHaveTextContent("q=kafka");
    });

    const calls = getMock.mock.calls.map((c) => c[1] as { params?: { query?: Record<string, unknown> } });
    expect(calls.some((c) => c.params?.query?.q === "kafka")).toBe(true);
  });

  it("jumps to the last page when the page is out of range", async () => {
    getMock.mockImplementation((_path: string, init?: { params?: { query?: { page?: number } } }) => {
      const p = init?.params?.query?.page;
      if (p === 5) {
        return Promise.resolve(ok({ items: [], total: 25, page: 5, size: 20 }));
      }
      return Promise.resolve(ok(page));
    });

    renderPage("/articles?page=5");

    await waitFor(() => {
      expect(getMock).toHaveBeenCalledWith(
        "/articles",
        expect.objectContaining({
          params: expect.objectContaining({ query: expect.objectContaining({ page: 1 }) }),
        }),
      );
    });
    await waitFor(() => {
      expect(screen.getByTestId("location").textContent).toContain("page=1");
    });
    expect(await screen.findByText("Первый материал")).toBeInTheDocument();
  });

  it("resets the page when a filter changes", async () => {
    getMock.mockResolvedValue(ok(page));

    renderPage("/articles?page=1");

    await screen.findByText("Первый материал");

    const input = screen.getByLabelText("Поиск");
    fireEvent.change(input, { target: { value: "kafka" } });
    fireEvent.click(screen.getByRole("button", { name: "Найти" }));

    await waitFor(() => {
      expect(screen.getByTestId("location").textContent).not.toContain("page=");
    });

    const lastCall = getMock.mock.calls[getMock.mock.calls.length - 1] as [
      string,
      { params?: { query?: Record<string, unknown> } },
    ];
    expect(lastCall[1].params?.query?.page).toBe(0);
    expect(lastCall[1].params?.query?.q).toBe("kafka");
  });
});
