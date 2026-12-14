// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";

import { App } from "./App";

function renderAt(path: string) {
  const queryClient = new QueryClient();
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

describe("App", () => {
  it("shows the header and the home placeholder at the root route", () => {
    renderAt("/");

    expect(screen.getByText("Editorial Lab")).toBeInTheDocument();
    expect(screen.getByText("Мои действия появятся здесь")).toBeInTheDocument();
  });

  it("shows NotFound for an unknown route", () => {
    renderAt("/no-such-page");

    expect(screen.getByText("Страница не найдена")).toBeInTheDocument();
    expect(screen.queryByText("Мои действия появятся здесь")).not.toBeInTheDocument();
  });
});
