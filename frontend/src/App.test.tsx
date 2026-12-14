// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { App } from "./App";
import { setRedirectImpl } from "./auth/oauth";
import { clearTokens, setTokens } from "./auth/tokenStore";

vi.mock("./auth/useMe", () => ({
  useMe: (enabled = true) => ({
    data: enabled
      ? {
          id: "u1",
          username: "alice",
          firstName: "Alice",
          lastName: "Author",
          memberships: [
            { id: "m1", office: { id: "o1", name: "Main" }, role: "author", active: true },
          ],
        }
      : undefined,
  }),
}));

vi.mock("./events/useLiveEvents", () => ({
  useLiveEvents: () => "open" as const,
}));

function renderAt(path: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

beforeEach(() => {
  // The test never leaves the page; a lost session would otherwise start a real redirect.
  setRedirectImpl(vi.fn());
});

afterEach(() => {
  vi.unstubAllGlobals();
  clearTokens();
});

describe("App", () => {
  it("shows my actions page when authenticated", async () => {
    setTokens({ accessToken: "at", refreshToken: "rt", expiresAt: Date.now() + 60_000 });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        new Response(JSON.stringify([]), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
      ),
    );

    renderAt("/");

    expect(await screen.findByText("Editorial Lab")).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Мои действия" })).toBeInTheDocument();
    expect(await screen.findByText("Действий нет")).toBeInTheDocument();
    expect(await screen.findByText("Alice Author")).toBeInTheDocument();
  });

  it("shows NotFound for an unknown route when authenticated", async () => {
    setTokens({ accessToken: "at", refreshToken: "rt", expiresAt: Date.now() + 60_000 });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        new Response(JSON.stringify([]), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
      ),
    );

    renderAt("/no-such-page");

    expect(await screen.findByText("Страница не найдена")).toBeInTheDocument();
  });

  it("shows signed out page", () => {
    renderAt("/signed-out");
    expect(screen.getByText("Вы вышли из системы")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Войти снова" })).toBeInTheDocument();
  });
});
