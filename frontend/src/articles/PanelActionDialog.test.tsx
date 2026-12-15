// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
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
      { action: "reject", label: "Отклонить", enabled: true, requiresReason: true },
      { action: "close-meaning", label: "Закрыть смысл", enabled: true, canOverride: true },
    ],
    blockers: [],
    ...overrides,
  };
}

function renderHeader(flush?: () => Promise<boolean>, queryClient?: QueryClient) {
  const client =
    queryClient ??
    new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });
  render(
    <MantineProvider>
      <QueryClientProvider client={client}>
        <ActionPanelHeader articleId={articleId} flush={flush} />
      </QueryClientProvider>
    </MantineProvider>,
  );
  return client;
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("PanelActionDialog", () => {
  it("submits comment, updates panel cache and invalidates queries", async () => {
    const nextPanel = panelResponse({ state: "review", currentAction: "review", buttons: [] });
    let currentPanel: unknown = panelResponse();
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (input.method === "POST" && path === `/api/v1/articles/${articleId}/actions/submit`) {
        currentPanel = nextPanel;
        return jsonResponse(200, nextPanel);
      }
      if (path === `/api/v1/articles/${articleId}/panel`) {
        return jsonResponse(200, currentPanel);
      }
      return jsonResponse(404, { title: "Не найдено", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const client = renderHeader();
    const invalidateSpy = vi.spyOn(client, "invalidateQueries");

    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Отправить на проверку" }));
    const dialog = await screen.findByRole("dialog", { name: "Отправить на проверку" });
    fireEvent.change(within(dialog).getByLabelText("Комментарий"), {
      target: { value: "Готово" },
    });
    fireEvent.click(within(dialog).getByRole("button", { name: "Подтвердить" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(await screen.findByText("На проверке")).toBeInTheDocument();
    expect(screen.getByText("Действие выполнено")).toBeInTheDocument();

    const post = (fetchMock.mock.calls as unknown as Array<[Request]>)
      .map(([input]) => input)
      .find((input) => input.method === "POST");
    expect(post?.url).toContain(`/api/v1/articles/${articleId}/actions/submit`);
    expect(await post?.clone().json()).toEqual({ comment: "Готово", override: false });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ["actions"] });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ["articles"] });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ["article", articleId] });
  });

  it("requires reason and disables submit until typed", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (input.method === "POST") {
        return jsonResponse(200, panelResponse({ state: "rejected", buttons: [] }));
      }
      return jsonResponse(200, panelResponse());
    });
    vi.stubGlobal("fetch", fetchMock);

    renderHeader();
    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Отклонить" }));
    const dialog = await screen.findByRole("dialog", { name: "Отклонить" });

    const submit = within(dialog).getByRole("button", { name: "Подтвердить" });
    expect(submit).toBeDisabled();
    fireEvent.change(within(dialog).getByLabelText(/Причина/), {
      target: { value: "Нужно доработать" },
    });
    expect(submit).toBeEnabled();
    fireEvent.click(submit);

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const post = (fetchMock.mock.calls as unknown as Array<[Request]>)
      .map(([input]) => input)
      .find((input) => input.method === "POST");
    expect(await post?.clone().json()).toEqual({ reason: "Нужно доработать", override: false });
  });

  it("sends override with reason when override is enabled", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (input.method === "POST") {
        return jsonResponse(200, panelResponse({ state: "meaningClosed", buttons: [] }));
      }
      return jsonResponse(200, panelResponse());
    });
    vi.stubGlobal("fetch", fetchMock);

    renderHeader();
    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Закрыть смысл" }));
    const dialog = await screen.findByRole("dialog", { name: "Закрыть смысл" });

    fireEvent.click(within(dialog).getByLabelText("Пройти несмотря на блокеры"));
    const submit = within(dialog).getByRole("button", { name: "Подтвердить" });
    expect(submit).toBeDisabled();
    fireEvent.change(within(dialog).getByLabelText(/Причина/), { target: { value: "Осознанно" } });
    expect(submit).toBeEnabled();
    fireEvent.click(submit);

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const post = (fetchMock.mock.calls as unknown as Array<[Request]>)
      .map(([input]) => input)
      .find((input) => input.method === "POST");
    expect(await post?.clone().json()).toEqual({
      reason: "Осознанно",
      override: true,
    });
  });

  it("shows blockers on 409 TRANSITION_BLOCKED and keeps dialog open", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      if (input.method === "POST") {
        return jsonResponse(409, {
          title: "Заблокировано",
          status: 409,
          code: "TRANSITION_BLOCKED",
          blockers: [{ kind: "finding", title: "Нужно исправить факт" }],
        });
      }
      return jsonResponse(200, panelResponse());
    });
    vi.stubGlobal("fetch", fetchMock);

    renderHeader();
    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Отправить на проверку" }));
    const dialog = await screen.findByRole("dialog", { name: "Отправить на проверку" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Подтвердить" }));

    expect(
      await screen.findByText("Переход заблокирован: Нужно исправить факт"),
    ).toBeInTheDocument();
    expect(screen.getByRole("dialog", { name: "Отправить на проверку" })).toBeInTheDocument();
  });

  it("shows 503 message and allows retry", async () => {
    let postCount = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      if (input.method === "POST") {
        postCount += 1;
        if (postCount === 1) {
          return jsonResponse(503, {
            title: "Недоступно",
            status: 503,
            code: "ENGINE_UNAVAILABLE",
            detail: "Движок недоступен",
          });
        }
        return jsonResponse(200, panelResponse({ state: "review", buttons: [] }));
      }
      return jsonResponse(200, panelResponse());
    });
    vi.stubGlobal("fetch", fetchMock);

    renderHeader();
    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Отправить на проверку" }));
    const dialog = await screen.findByRole("dialog", { name: "Отправить на проверку" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Подтвердить" }));

    expect(
      await screen.findByText("Движок процессов недоступен, попробуйте ещё раз"),
    ).toBeInTheDocument();
    const submit = within(dialog).getByRole("button", { name: "Подтвердить" });
    expect(submit).toBeEnabled();
    fireEvent.click(submit);

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const posts = (fetchMock.mock.calls as unknown as Array<[Request]>)
      .map(([input]) => input)
      .filter((input) => input.method === "POST");
    expect(posts).toHaveLength(2);
  });

  it("blocks POST when flush fails", async () => {
    const fetchMock = vi.fn(async () => jsonResponse(200, panelResponse()));
    vi.stubGlobal("fetch", fetchMock);
    const flush = vi.fn(async () => false);

    renderHeader(flush);
    await screen.findByText("Черновик");
    fireEvent.click(screen.getByRole("button", { name: "Отправить на проверку" }));
    const dialog = await screen.findByRole("dialog", { name: "Отправить на проверку" });
    fireEvent.click(within(dialog).getByRole("button", { name: "Подтвердить" }));

    expect(await screen.findByText("Сначала сохраните черновик")).toBeInTheDocument();
    expect(flush).toHaveBeenCalledTimes(1);
    const posts = (fetchMock.mock.calls as unknown as Array<[Request]>)
      .map(([input]) => input)
      .filter((input) => input.method === "POST");
    expect(posts).toHaveLength(0);
  });
});
