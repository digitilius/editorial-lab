// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AuthProvider } from "./AuthProvider";
import { ProtectedRoute } from "./ProtectedRoute";
import { SignedOutPage } from "./SignedOutPage";
import { UserMenu } from "./UserMenu";
import { resetRedirectImpl, setRedirectImpl } from "./oauth";
import { clearTokens, setTokens } from "./tokenStore";

vi.mock("./useMe", () => ({
  useMe: (enabled = true) => ({
    data: enabled
      ? {
          id: "u1",
          username: "alice",
          firstName: "Alice",
          lastName: "Author",
          memberships: [
            { id: "m1", office: { id: "o1", name: "Main Office" }, role: "author", active: true },
            { id: "m2", office: { id: "o2", name: "News" }, role: "editor", active: true },
          ],
        }
      : undefined,
  }),
}));

function LocationDisplay() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname}</div>;
}

function renderApp(path = "/") {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <AuthProvider>
            <LocationDisplay />
            <Routes>
              <Route path="/signed-out" element={<SignedOutPage />} />
              <Route element={<ProtectedRoute />}>
                <Route
                  path="/"
                  element={
                    <div>
                      <UserMenu />
                      <span>Home content</span>
                    </div>
                  }
                />
              </Route>
            </Routes>
          </AuthProvider>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  clearTokens();
  resetRedirectImpl();
  vi.unstubAllGlobals();
  sessionStorage.clear();
  localStorage.clear();
});

describe("ProtectedRoute", () => {
  it("redirects anonymous user to /oauth2/authorize exactly once", async () => {
    const redirect = vi.fn();
    setRedirectImpl(redirect);

    renderApp("/?q=1");

    expect(await screen.findByText("Переходим на страницу входа…")).toBeInTheDocument();
    await vi.waitFor(() => expect(redirect).toHaveBeenCalledTimes(1));
    const url = new URL(String(redirect.mock.calls[0]?.[0]), "http://localhost:5173");
    expect(url.pathname).toBe("/oauth2/authorize");
    const pending = JSON.parse(String(sessionStorage.getItem("editorial-lab.pending-login")));
    expect(pending.returnTo).toBe("/?q=1");
  });

  it("starts a new sign-in when the session is lost while a protected page is open", async () => {
    setTokens({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: Date.now() + 60_000 });
    const redirect = vi.fn();
    setRedirectImpl(redirect);

    renderApp("/");
    expect(await screen.findByText("Home content")).toBeInTheDocument();
    expect(redirect).not.toHaveBeenCalled();

    act(() => clearTokens());

    await vi.waitFor(() => expect(redirect).toHaveBeenCalledTimes(1));
  });

  it("renders user name and office badges when authenticated and logs out", async () => {
    setTokens({ accessToken: "at-1", refreshToken: "rt-1", expiresAt: Date.now() + 60_000 });
    const fetchMock = vi.fn(async (_input: string | Request) => new Response(null, { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    const redirect = vi.fn();
    setRedirectImpl(redirect);
    const user = userEvent.setup();

    renderApp("/");

    expect(await screen.findByText("Home content")).toBeInTheDocument();
    expect(await screen.findByText("Alice Author")).toBeInTheDocument();
    expect(screen.getByText("Main Office · автор")).toBeInTheDocument();
    expect(screen.getByText("News · редактор")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Выйти" }));

    expect(await screen.findByText("Вы вышли из системы")).toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent("/signed-out");
    const revokeCalls = fetchMock.mock.calls.filter(([input]) => String(input).includes("/oauth2/revoke"));
    expect(revokeCalls).toHaveLength(2);
    // Logging out must not start a new sign-in redirect.
    expect(redirect).not.toHaveBeenCalled();
  });
});
