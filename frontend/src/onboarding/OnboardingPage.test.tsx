// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { OnboardingPage } from "./OnboardingPage";
import { OnboardingRedirect } from "./OnboardingRedirect";

type Me = components["schemas"]["Me"];

const patchMutate = vi.fn();
const navigateMock = vi.fn();

let mockMe: Me;

vi.mock("../auth/useMe", () => ({
  useMe: () => ({
    data: mockMe,
    isPending: false,
    error: null,
  }),
}));

vi.mock("../auth/usePatchOnboarding", () => ({
  usePatchOnboarding: () => ({
    mutateAsync: patchMutate,
    isPending: false,
  }),
}));

vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal<typeof import("react-router-dom")>();
  return {
    ...actual,
    useNavigate: () => navigateMock,
  };
});

function pendingMe(): Me {
  return {
    id: "u1",
    username: "alice",
    memberships: [
      {
        id: "m1",
        role: "editor",
        active: true,
        office: {
          id: "o1",
          name: "Office",
          workMode: "SOLO",
          demoArticleId: "demo-123",
        },
      },
    ],
    defaultOffice: "o1",
    onboarding: { state: "PENDING" },
  };
}

function renderWizard(initialEntry = "/onboarding") {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialEntry]}>
          <Routes>
            <Route path="/onboarding" element={<OnboardingPage />} />
            <Route path="/" element={<div>Home page</div>} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

describe("OnboardingPage", () => {
  beforeEach(() => {
    patchMutate.mockReset();
    navigateMock.mockReset();
    patchMutate.mockResolvedValue({});
    mockMe = pendingMe();
  });

  it("skips onboarding from step 1 and navigates to /articles", async () => {
    renderWizard();
    expect(await screen.findByText("Добро пожаловать в Editorial Lab")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Пропустить" }));
    expect(patchMutate).toHaveBeenCalledWith({ state: "SKIPPED" });
    expect(navigateMock).toHaveBeenCalledWith("/articles", { replace: true });
  });

  it("navigates to /articles/new?mode=paste after CHECK_TEXT flow and supports Back", async () => {
    renderWizard();
    await userEvent.click(await screen.findByText("Проверить свой текст"));
    expect(screen.getByText("Вы один или с командой?")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Назад" }));
    expect(screen.getByText("С чего начнём?")).toBeInTheDocument();

    await userEvent.click(screen.getByText("Проверить свой текст"));
    await userEvent.click(screen.getByRole("button", { name: "Начать работу" }));
    expect(patchMutate).toHaveBeenCalledWith({
      state: "DONE",
      preferredStartFlow: "CHECK_TEXT",
      workMode: "SOLO",
    });
    expect(navigateMock).toHaveBeenCalledWith("/articles/new?mode=paste", { replace: true });
  });

  it("navigates to /articles/new?mode=writer with TEAM workMode when selected", async () => {
    renderWizard();
    await userEvent.click(await screen.findByText("Написать с ИИ-писателем"));
    await userEvent.click(screen.getByText("С командой"));
    await userEvent.click(screen.getByRole("button", { name: "Начать работу" }));
    expect(patchMutate).toHaveBeenCalledWith({
      state: "DONE",
      preferredStartFlow: "WRITER",
      workMode: "TEAM",
    });
    expect(navigateMock).toHaveBeenCalledWith("/articles/new?mode=writer", { replace: true });
  });

  it("navigates to demo article when DEMO flow is chosen", async () => {
    renderWizard();
    await userEvent.click(await screen.findByText("Посмотреть готовый пример"));
    await userEvent.click(screen.getByRole("button", { name: "Начать работу" }));
    expect(patchMutate).toHaveBeenCalledWith({
      state: "DONE",
      preferredStartFlow: "DEMO",
      workMode: "SOLO",
    });
    expect(navigateMock).toHaveBeenCalledWith("/articles/demo-123", { replace: true });
  });

  it("redirects existing users with null onboarding away from /onboarding", async () => {
    mockMe = { ...pendingMe(), onboarding: undefined };
    renderWizard();
    expect(await screen.findByText("Home page")).toBeInTheDocument();
  });

  it("redirects DONE users away from /onboarding", async () => {
    mockMe = { ...pendingMe(), onboarding: { state: "DONE" } };
    renderWizard();
    expect(await screen.findByText("Home page")).toBeInTheDocument();
  });
});

describe("OnboardingRedirect", () => {
  beforeEach(() => {
    mockMe = pendingMe();
  });

  it("redirects PENDING user from / to /onboarding", async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/"]}>
            <OnboardingRedirect />
            <Routes>
              <Route path="/" element={<div>Dashboard</div>} />
              <Route path="/onboarding" element={<div>Wizard</div>} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );
    expect(await screen.findByText("Wizard")).toBeInTheDocument();
  });

  it("does not redirect users with null onboarding", async () => {
    mockMe = { ...pendingMe(), onboarding: undefined };
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/"]}>
            <OnboardingRedirect />
            <Routes>
              <Route path="/" element={<div>Dashboard</div>} />
              <Route path="/onboarding" element={<div>Wizard</div>} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );
    expect(await screen.findByText("Dashboard")).toBeInTheDocument();
  });
});
