// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { DIGEST_AUTOSAVE_DEBOUNCE_MS } from "../digests/useDigestItemEdits";
import { DigestSelectionPage } from "./DigestSelectionPage";

type Digest = components["schemas"]["Digest"];

const { getMock, patchMock, postMock } = vi.hoisted(() => ({
  getMock: vi.fn(),
  patchMock: vi.fn(),
  postMock: vi.fn(),
}));

vi.mock("../api/client", () => ({
  apiClient: { GET: getMock, PATCH: patchMock, POST: postMock },
}));

const officeId = "o1";
const digestId = "d1";
const path = `/offices/${officeId}/digests/${digestId}`;

function ok<T>(data: T) {
  return { data, error: undefined, response: new Response(null, { status: 200 }) };
}

function err(status: number, body: unknown) {
  return {
    data: undefined,
    error: body,
    response: new Response(JSON.stringify(body), {
      status,
      headers: { "Content-Type": "application/problem+json" },
    }),
  };
}

function item(overrides: Partial<Digest["items"][number]> = {}): Digest["items"][number] {
  return {
    id: "item-1",
    title: "Вымышленный заголовок новости",
    summary: "Краткое содержание с example.com",
    sourceUrl: "https://www.example.com/news/1",
    recommendation: "Рекомендуем включить в дайджест",
    selected: false,
    ...overrides,
  };
}

function digest(overrides: Partial<Digest> = {}): Digest {
  return {
    id: digestId,
    status: "SELECTION",
    items: [item()],
    periodStart: "2026-12-01T00:00:00Z",
    periodEnd: "2026-12-07T00:00:00Z",
    ...overrides,
  };
}

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route path="/offices/:officeId/digests/:digestId" element={<DigestSelectionPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.clearAllMocks();
});

describe("DigestSelectionPage", () => {
  it("renders selection item with source link attrs", async () => {
    getMock.mockResolvedValue(ok(digest()));
    renderPage();

    expect(await screen.findByText("example.com")).toBeInTheDocument();
    const external = screen.getByRole("link", { name: "Открыть источник" });
    expect(external).toHaveAttribute("href", "https://www.example.com/news/1");
    expect(external).toHaveAttribute("target", "_blank");
    expect(external).toHaveAttribute("rel", "noopener noreferrer");
    expect(screen.getByLabelText("В перевод")).toBeInTheDocument();
  });

  it("updates selected count when toggling", async () => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(ok(digest({ items: [item({ selected: true, translationMode: "full" })] })));
    renderPage();

    await screen.findByText("Выбрано: 0");
    fireEvent.click(screen.getByLabelText("В перевод"));
    expect(screen.getByText("Выбрано: 1")).toBeInTheDocument();
  });

  it("saves on explicit button with PATCH body", async () => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(ok(digest({ items: [item({ selected: true, translationMode: "full" })] })));
    renderPage();

    await screen.findByLabelText("В перевод");
    fireEvent.click(screen.getByLabelText("В перевод"));
    fireEvent.click(screen.getByRole("button", { name: "Сохранить" }));

    await waitFor(() => expect(patchMock).toHaveBeenCalled());
    const call = patchMock.mock.calls[0]![1] as { body: { items: unknown[] } };
    expect(call.body.items[0]).toMatchObject({
      id: "item-1",
      selected: true,
      translationMode: "full",
    });
  });

  it("autosaves after debounce", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      getMock.mockResolvedValue(ok(digest()));
      patchMock.mockResolvedValue(
        ok(digest({ items: [item({ selected: true, translationMode: "summary" })] })),
      );
      renderPage();

      await screen.findByLabelText("В перевод");
      fireEvent.click(screen.getByLabelText("В перевод"));
      fireEvent.click(screen.getByText("Конспект"));

      await vi.advanceTimersByTimeAsync(DIGEST_AUTOSAVE_DEBOUNCE_MS + 100);
      await waitFor(() => expect(patchMock).toHaveBeenCalled());
    } finally {
      vi.useRealTimers();
    }
  });

  it("completes with confirmation and flush", async () => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(ok(digest({ items: [item({ selected: true, translationMode: "full" })] })));
    postMock.mockResolvedValue(ok({ digestId, status: "COMPLETED", buttons: [] }));

    renderPage();
    await screen.findByRole("button", { name: "Завершить отбор и запустить переводы" });
    fireEvent.click(screen.getByLabelText("В перевод"));
    fireEvent.click(screen.getByRole("button", { name: "Завершить отбор и запустить переводы" }));

    const modal = await screen.findByRole("dialog");
    expect(within(modal).getByText(/Будет запущено переводов: 1/)).toBeInTheDocument();
    fireEvent.click(within(modal).getByRole("button", { name: "Подтвердить" }));

    await waitFor(() => expect(patchMock).toHaveBeenCalled());
    await waitFor(() => expect(postMock).toHaveBeenCalled());
    const postBody = postMock.mock.calls[0]![1] as { body: { override: boolean } };
    expect(postBody.body).toEqual({ override: false });
  });

  it("shows zero-selection confirmation and still completes", async () => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(ok(digest()));
    postMock.mockResolvedValue(ok({ digestId, status: "COMPLETED", buttons: [] }));

    renderPage();
    fireEvent.click(await screen.findByRole("button", { name: "Завершить отбор и запустить переводы" }));
    const modal = await screen.findByRole("dialog");
    expect(
      within(modal).getByText(/Ни одна статья не выбрана/),
    ).toBeInTheDocument();
    fireEvent.click(within(modal).getByRole("button", { name: "Подтвердить" }));
    await waitFor(() => expect(postMock).toHaveBeenCalled());
  });

  it("does not complete when flush fails", async () => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(err(422, { status: 422, title: "Bad", detail: "invalid" }));

    renderPage();
    await screen.findByLabelText("В перевод");
    fireEvent.click(screen.getByLabelText("В перевод"));
    fireEvent.click(screen.getByRole("button", { name: "Завершить отбор и запустить переводы" }));

    const modal = await screen.findByRole("dialog");
    fireEvent.click(within(modal).getByRole("button", { name: "Подтвердить" }));

    await waitFor(() => expect(patchMock).toHaveBeenCalled());
    expect(postMock).not.toHaveBeenCalled();
    expect(
      await within(modal).findByText(/Не удалось сохранить изменения/),
    ).toBeInTheDocument();
  });

  it("shows COLLECTING read-only state", async () => {
    getMock.mockResolvedValue(ok(digest({ status: "COLLECTING" })));
    renderPage();
    expect(await screen.findByText("Идёт сбор материалов…")).toBeInTheDocument();
    expect(screen.getByLabelText("В перевод")).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Сохранить" })).not.toBeInTheDocument();
  });

  it("shows COMPLETED read-only with article link", async () => {
    getMock.mockResolvedValue(
      ok(
        digest({
          status: "COMPLETED",
          items: [
            item({
              selected: true,
              translationMode: "full",
              createdArticleId: "art-99",
            }),
          ],
        }),
      ),
    );
    renderPage();
    expect(await screen.findByText("Выбрано")).toBeInTheDocument();
    const materialLink = screen.getByRole("link", { name: "Открыть материал перевода" });
    expect(materialLink).toHaveAttribute("href", "/articles/art-99");
  });

  it("shows load error for 404", async () => {
    getMock.mockResolvedValue(err(404, { status: 404, title: "Not found", detail: "missing" }));
    renderPage();
    expect(await screen.findByText(/Дайджест не найден/)).toBeInTheDocument();
  });
  it("switches translation mode and edits the note, sending both in PATCH", async () => {
    getMock.mockResolvedValue(ok(digest({ items: [item({ selected: true, translationMode: "full" })] })));
    patchMock.mockResolvedValue(
      ok(digest({ items: [item({ selected: true, translationMode: "summary", assistantNote: "Сделать конспект" })] })),
    );
    renderPage();

    await screen.findByText("Выбрано: 1");
    fireEvent.click(screen.getByText("Конспект"));
    fireEvent.change(screen.getByLabelText("Комментарий ассистенту"), {
      target: { value: "Сделать конспект" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Сохранить" }));

    await waitFor(() => expect(patchMock).toHaveBeenCalled());
    const call = patchMock.mock.calls[0]![1] as { body: { items: unknown[] } };
    expect(call.body.items[0]).toMatchObject({
      id: "item-1",
      translationMode: "summary",
      assistantNote: "Сделать конспект",
    });
  });

  it("shows load error for 403", async () => {
    getMock.mockResolvedValue(err(403, { status: 403, title: "Forbidden", detail: "denied" }));
    renderPage();
    expect(await screen.findByText(/Недостаточно прав/)).toBeInTheDocument();
  });

  it.each([
    [409, /Состояние дайджеста изменилось/],
    [422, /invalid/],
  ])("shows save error for %s", async (status, pattern) => {
    getMock.mockResolvedValue(ok(digest()));
    patchMock.mockResolvedValue(err(status, { status, title: "Error", detail: "invalid" }));
    renderPage();

    await screen.findByLabelText("В перевод");
    fireEvent.click(screen.getByLabelText("В перевод"));
    fireEvent.click(screen.getByRole("button", { name: "Сохранить" }));
    expect(await screen.findByText(pattern)).toBeInTheDocument();
  });

  it.each([
    [403, /Недостаточно прав/],
    [409, /Состояние дайджеста изменилось/],
    [503, /Движок процессов недоступен/],
  ])("shows complete error for %s", async (status, pattern) => {
    getMock.mockResolvedValue(ok(digest()));
    postMock.mockResolvedValue(err(status, { status, title: "Error", detail: "x" }));
    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Завершить отбор и запустить переводы" }));
    const modal = await screen.findByRole("dialog");
    fireEvent.click(within(modal).getByRole("button", { name: "Подтвердить" }));
    expect(await within(modal).findByText(pattern)).toBeInTheDocument();
  });
});
