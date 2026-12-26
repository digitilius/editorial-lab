// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ReleaseGatePage } from "./ReleaseGatePage";

const { getMock, postMock } = vi.hoisted(() => ({
  getMock: vi.fn(),
  postMock: vi.fn(),
}));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, POST: postMock, PUT: vi.fn() },
}));

vi.mock("../auth", () => ({
  useMe: () => ({
    data: { memberships: [{ office: { id: "o1" }, role: "editor", active: true }] },
  }),
}));

const navigateMock = vi.fn();
vi.mock("react-router-dom", async (importOriginal) => {
  const actual = await importOriginal<typeof import("react-router-dom")>();
  return { ...actual, useNavigate: () => navigateMock };
});

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

const releaseGate = {
  articleId: "a1",
  title: "Перевод",
  textVersionNumber: 2,
  proofreadCompletedAt: "2026-01-01T12:00:00Z",
  proofreadEditor: { fullName: "Редактор" },
  mandatoryOpenFindingsCount: 1,
  publication: {
    articleId: "a1",
    categories: [],
    tags: [],
    attribution: "",
    editorNote: "",
    aiDisclosure: false,
  },
  checklist: {
    passedCount: 1,
    blockingCount: 6,
    items: [
      {
        id: "mandatoryFindings",
        title: "Открытые обязательные находки: 1",
        status: "blocking",
        summary: "Требуется разбор",
      },
    ],
  },
  preview: {
    title: "Перевод",
    byline: "Оригинал: example.com.",
    tags: [],
    body: null,
    originalLabel: "example.com",
    translationMode: "full",
  },
};

afterEach(() => {
  vi.clearAllMocks();
  navigateMock.mockReset();
});

describe("ReleaseGatePage", () => {
  it("shows Russian release gate UI and gates override approve", async () => {
    getMock.mockImplementation(async (url: string) => {
      if (url === "/articles/{id}/release-gate") return ok(releaseGate);
      if (url === "/articles/{id}") {
        return ok({
          id: "a1",
          title: "Перевод",
          office: { id: "o1", name: "BPMS" },
          translationMode: "full",
        });
      }
      if (url === "/articles/{id}/panel") {
        return ok({
          state: "review",
          buttons: [
            { action: "approve", label: "x", enabled: true, canOverride: true },
            { action: "return", label: "y", enabled: true, canOverride: false },
          ],
          blockers: [{ kind: "finding", title: "F" }],
        });
      }
      return ok(null);
    });

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/articles/a1/release-gate"]}>
            <Routes>
              <Route path="/articles/:id/release-gate" element={<ReleaseGatePage />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );

    expect(await screen.findByRole("heading", { name: /Шлюз выпуска/ })).toBeInTheDocument();
    expect(screen.getByText(/публикация выполняется ИИ-ассистентом/)).toBeInTheDocument();
    expect(screen.getByText(/Блокирует: 6/)).toBeInTheDocument();

    const approve = screen.getByRole("button", { name: "Разрешить выпуск" });
    const overrideAlert = await screen.findByRole("alert");
    expect(overrideAlert).toHaveTextContent("Выпуск с открытой обязательной находкой");
    expect(approve).toBeDisabled();
    const overrideBox = within(overrideAlert);
    await userEvent.type(overrideBox.getByLabelText(/Причина обхода/), "причина");
    await userEvent.click(
      overrideBox.getByLabelText(/Подтверждаю: ответственность за решение беру на себя/),
    );
    expect(approve).toBeEnabled();

    postMock.mockResolvedValue(ok({ buttons: [], blockers: [] }));
    await userEvent.click(approve);
    await waitFor(() => expect(postMock).toHaveBeenCalled());
    const [, postOptions] = postMock.mock.calls[0] as [
      string,
      { params: { path: { id: string; action: string } }; body: { override?: boolean; reason?: string } },
    ];
    expect(postOptions.params.path).toEqual({ id: "a1", action: "approve" });
    expect(postOptions.body.override).toBe(true);
    expect(postOptions.body.reason).toBe("причина");
  });

  it("redirects non-translation articles to article page", async () => {
    getMock.mockImplementation(async (url: string) => {
      if (url === "/articles/{id}/release-gate") return ok({ ...releaseGate, articleId: "mvp" });
      if (url === "/articles/{id}") {
        return ok({ id: "mvp", title: "MVP", office: { id: "o1", name: "X" } });
      }
      return ok(null);
    });

    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <MemoryRouter initialEntries={["/articles/mvp/release-gate"]}>
            <Routes>
              <Route path="/articles/:id/release-gate" element={<ReleaseGatePage />} />
            </Routes>
          </MemoryRouter>
        </QueryClientProvider>
      </MantineProvider>,
    );

    await waitFor(() => expect(navigateMock).toHaveBeenCalledWith("/articles/mvp", { replace: true }));
  });
});