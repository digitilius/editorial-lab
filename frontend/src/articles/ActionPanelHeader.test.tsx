// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { ActionPanelHeader } from "./ActionPanelHeader";

const articleId = "00000000-0000-4000-8000-000000000135";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function panelResponse(overrides: Record<string, unknown> = {}) {
  return {
    articleId,
    state: "draft",
    currentAction: "write",
    assignee: { membershipId: "m-1", fullName: "Иван Тестов" },
    buttons: [
      { action: "submit", label: "Отправить на проверку", enabled: true },
      { action: "reject", label: "Отклонить", enabled: false, requiresReason: true },
    ],
    blockers: [],
    ...overrides,
  };
}

function renderHeader(onAction?: (button: { action: string }) => void, queryClient?: QueryClient) {
  const client =
    queryClient ??
    new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
  render(
    <MantineProvider>
      <QueryClientProvider client={client}>
        <ActionPanelHeader articleId={articleId} onAction={onAction as never} />
      </QueryClientProvider>
    </MantineProvider>,
  );
  return client;
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("ActionPanelHeader", () => {
  it("renders state, current action, assignee, buttons and blockers", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse(
        200,
        panelResponse({
          state: "review",
          currentAction: "review",
          assignee: { membershipId: "m-2", fullName: "Мария Редактор" },
          blockers: [{ kind: "finding", id: "f-1", title: "Нужно исправить факт" }],
        }),
      ),
    );
    vi.stubGlobal("fetch", fetchMock);
    const onAction = vi.fn();

    renderHeader(onAction);

    expect(await screen.findByText("На проверке")).toBeInTheDocument();
    expect(screen.getByText("Текущий шаг: review")).toBeInTheDocument();
    expect(screen.getByText("Исполнитель: Мария Редактор")).toBeInTheDocument();

    const submit = screen.getByRole("button", { name: "Отправить на проверку" });
    const reject = screen.getByRole("button", { name: "Отклонить" });
    expect(submit).toBeEnabled();
    expect(reject).toBeDisabled();
    fireEvent.click(submit);
    expect(onAction).toHaveBeenCalledWith(
      expect.objectContaining({ action: "submit", label: "Отправить на проверку" }),
    );

    expect(screen.getByText("Что мешает:")).toBeInTheDocument();
    expect(screen.getByText("Нужно исправить факт")).toBeInTheDocument();
  });

  it("shows unassigned label and disables buttons when no onAction is provided", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        jsonResponse(
          200,
          panelResponse({
            state: "assignment",
            currentAction: null,
            assignee: null,
            blockers: [],
          }),
        ),
      ),
    );

    renderHeader();

    expect(await screen.findByText("Назначение")).toBeInTheDocument();
    expect(screen.getByText("Исполнитель не назначен")).toBeInTheDocument();
    expect(screen.queryByText(/Текущий шаг:/)).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Отправить на проверку" })).toBeDisabled();
  });

  it("shows error and retries", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        jsonResponse(500, { title: "Ошибка", detail: "Сервис недоступен", status: 500 }),
      )
      .mockResolvedValueOnce(jsonResponse(200, panelResponse({ state: "meaningClosed" })));
    vi.stubGlobal("fetch", fetchMock);

    renderHeader();

    expect(await screen.findByText("Не удалось загрузить панель")).toBeInTheDocument();
    expect(screen.getByText("Сервис недоступен")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Повторить" }));

    expect(await screen.findByText("Смысл закрыт")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("uses query key [article, id, panel] so article invalidation refetches it", async () => {
    const fetchMock = vi.fn(async () => jsonResponse(200, panelResponse()));
    vi.stubGlobal("fetch", fetchMock);
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    renderHeader(undefined, client);

    expect(await screen.findByText("Черновик")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await client.invalidateQueries({ queryKey: ["article", articleId] });

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
    const request = (fetchMock.mock.calls[1] as unknown[] | undefined)?.[0] as Request;
    expect(new URL(request.url).pathname).toBe(`/api/v1/articles/${articleId}/panel`);
  });
});
