// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AuthProvider } from "./AuthProvider";
import { CallbackPage } from "./CallbackPage";
import { resetRedirectImpl, setRedirectImpl } from "./oauth";
import { clearTokens } from "./tokenStore";

function LocationDisplay() {
  const location = useLocation();
  return <div data-testid="location">{`${location.pathname}${location.search}`}</div>;
}

function renderAt(path: string) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <AuthProvider>
            <LocationDisplay />
            <Routes>
              <Route path="/oauth2/callback" element={<CallbackPage />} />
              <Route path="/" element={<div>Home</div>} />
              <Route path="/target" element={<div>Target</div>} />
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

describe("CallbackPage", () => {
  it("completes login and navigates to returnTo", async () => {
    sessionStorage.setItem(
      "editorial-lab.pending-login",
      JSON.stringify({ state: "s1", codeVerifier: "v1", returnTo: "/target?ok=1" }),
    );
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        new Response(JSON.stringify({ access_token: "at", refresh_token: "rt", expires_in: 900 }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
      ),
    );

    renderAt("/oauth2/callback?code=c1&state=s1");

    expect(await screen.findByText("Target")).toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent("/target?ok=1");
  });

  it("shows error and does not redirect on error callback", async () => {
    const redirect = vi.fn();
    setRedirectImpl(redirect);
    // no pending login
    renderAt("/oauth2/callback?error=access_denied&state=s1");

    expect(await screen.findByText("Не удалось войти")).toBeInTheDocument();
    expect(screen.getByText("access_denied")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Войти снова" })).toBeInTheDocument();
    expect(screen.getByTestId("location")).toHaveTextContent("/oauth2/callback");
    expect(redirect).not.toHaveBeenCalled();
  });
});
