// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { UserMenu } from "../auth/UserMenu";
import { AppLayout } from "../pages/AppLayout";

type Me = components["schemas"]["Me"];

const patchWorkModeMutate = vi.fn();
let mockMe: Me;

vi.mock("../auth/AuthProvider", () => ({
  useAuth: () => ({ status: "authenticated", logout: vi.fn() }),
}));

vi.mock("../auth/useMe", () => ({
  useMe: () => ({ data: mockMe, isPending: false, error: null }),
}));

vi.mock("../events/useLiveEvents", () => ({
  useLiveEvents: () => "open",
}));

vi.mock("../office/usePatchOfficeWorkMode", () => ({
  usePatchOfficeWorkMode: () => ({
    mutateAsync: patchWorkModeMutate,
    isPending: false,
  }),
}));

function makeMe(workMode: "SOLO" | "TEAM", role: "editor" | "author" = "editor"): Me {
  return {
    id: "u1",
    username: "alice",
    firstName: "Алиса",
    memberships: [
      {
        id: "m1",
        role,
        active: true,
        office: { id: "o1", name: "Редакция Алисы", workMode },
      },
    ],
    defaultOffice: "o1",
  };
}

function renderWithProviders(ui: React.ReactNode) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/articles"]}>{ui}</MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

describe("SOLO vs TEAM progressive disclosure", () => {
  beforeEach(() => {
    patchWorkModeMutate.mockReset();
    patchWorkModeMutate.mockResolvedValue({ id: "o1", workMode: "TEAM" });
  });

  it("hides Digests and Glossary in AppLayout navbar in SOLO mode", () => {
    mockMe = makeMe("SOLO");
    renderWithProviders(<AppLayout />);
    expect(screen.getByText("Мои действия")).toBeInTheDocument();
    expect(screen.getByText("Материалы")).toBeInTheDocument();
    expect(screen.queryByText("Дайджесты")).not.toBeInTheDocument();
    expect(screen.queryByText("Глоссарий")).not.toBeInTheDocument();
  });

  it("shows Digests and Glossary in AppLayout navbar in TEAM mode", () => {
    mockMe = makeMe("TEAM");
    renderWithProviders(<AppLayout />);
    expect(screen.getByText("Дайджесты")).toBeInTheDocument();
    expect(screen.getByText("Глоссарий")).toBeInTheDocument();
  });

  it("lets an editor switch SOLO -> TEAM from UserMenu", async () => {
    mockMe = makeMe("SOLO", "editor");
    renderWithProviders(<UserMenu />);
    expect(screen.getByText("Режим работы")).toBeInTheDocument();
    await userEvent.click(screen.getByText("Команда"));
    expect(patchWorkModeMutate).toHaveBeenCalledWith({ workMode: "TEAM" });
  });

  it("hides work-mode switch in UserMenu for author-only users", () => {
    mockMe = makeMe("SOLO", "author");
    renderWithProviders(<UserMenu />);
    expect(screen.queryByText("Режим работы")).not.toBeInTheDocument();
  });
});
