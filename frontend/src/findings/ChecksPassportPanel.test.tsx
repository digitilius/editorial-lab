// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { ChecksPassportPanel } from "./ChecksPassportPanel";
import type { CheckRun } from "./findingsApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const runsPath = `/api/v1/articles/${articleId}/runs`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, body: string) =>
  new Response(body, {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

function versionSummary(overrides: Record<string, unknown> = {}) {
  return {
    id: "v-1",
    number: 2,
    reason: "manual",
    authorKind: "human",
    comment: null,
    committedBy: { membershipId: "m-1", fullName: "Иван Тестов" },
    createdAt: "2026-12-15T10:00:00Z",
    hash: "h1",
    ...overrides,
  };
}

function checkRun(
  overrides: Partial<CheckRun> & Pick<CheckRun, "id" | "checkType" | "status">,
): CheckRun {
  return {
    article: articleId,
    version: versionSummary() as components["schemas"]["TextVersionSummary"],
    scope: "full",
    selfCheck: false,
    initiator: { membershipId: "m-1", fullName: "Анна Автор" },
    startedAt: "2026-12-15T10:00:00Z",
    finishedAt: "2026-12-15T10:05:00Z",
    ...overrides,
  };
}

function renderPanel(
  fetchMock: ReturnType<typeof vi.fn>,
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  vi.stubGlobal("fetch", fetchMock);
  render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <ChecksPassportPanel articleId={articleId} />
      </QueryClientProvider>
    </MantineProvider>,
  );
  return queryClient;
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("ChecksPassportPanel", () => {
  it("shows wave-1 summary and passport history in API order", async () => {
    const passport: CheckRun[] = [
      checkRun({
        id: "run-typography-new",
        checkType: "typography",
        status: "done",
        scope: "full",
        findingCounts: { mandatory: 1, advisory: 0 },
      }),
      checkRun({
        id: "run-style-old",
        checkType: "style",
        status: "outdated",
        scope: "changed_blocks",
        version: versionSummary({ number: 1 }) as components["schemas"]["TextVersionSummary"],
      }),
      checkRun({
        id: "run-typography-old",
        checkType: "typography",
        status: "failed",
        error: "Сбой движка",
        version: versionSummary({ number: 1 }) as components["schemas"]["TextVersionSummary"],
      }),
    ];
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, passport);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Журнал прогонов")).toBeInTheDocument();
    expect(screen.getAllByText("Типографика").length).toBeGreaterThan(0);
    expect(screen.getAllByText("Актуально").length).toBeGreaterThan(0);
    expect(screen.getByText("Не запускалась")).toBeInTheDocument();
    expect(screen.getAllByText("v2").length).toBeGreaterThan(0);

    const rows = screen.getAllByRole("row");
    const dataRows = rows.slice(1);
    expect(within(dataRows[0]!).getByText("Типографика")).toBeInTheDocument();
    expect(within(dataRows[1]!).getByText("Стиль")).toBeInTheDocument();
    expect(within(dataRows[0]!).getByText("Весь текст")).toBeInTheDocument();
    expect(within(dataRows[1]!).getByText("Изменённые блоки")).toBeInTheDocument();
  });

  it("starts a full run with default wave-1 types", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toEqual({
          types: ["typography", "glossary", "style"],
          scope: "full",
        });
        return jsonResponse(202, []);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Запуск проверок")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Запустить проверки" }));

    expect(await screen.findByText("Проверки поставлены в очередь")).toBeInTheDocument();
    await waitFor(() => {
      expect(fetchMock.mock.calls.filter(([req]) => (req as Request).method === "POST")).toHaveLength(
        1,
      );
    });
  });

  it("posts changed_blocks scope, selfCheck and selected types", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "POST") {
        const body = await input.clone().json();
        expect(body).toEqual({
          types: ["typography", "style"],
          scope: "changed_blocks",
          selfCheck: true,
        });
        return jsonResponse(202, []);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Запуск проверок")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("radio", { name: "Изменённые блоки" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Глоссарий" }));
    fireEvent.click(screen.getByRole("switch", { name: "Самопроверка" }));
    fireEvent.click(screen.getByRole("button", { name: "Запустить проверки" }));

    await waitFor(() => {
      expect(fetchMock.mock.calls.some(([req]) => (req as Request).method === "POST")).toBe(true);
    });
  });

  it("shows API error when start returns 409", async () => {
    const detail = "Сначала зафиксируйте версию материала";
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      if (path === runsPath && input.method === "POST") {
        return problemResponse(
          409,
          JSON.stringify({ title: "Конфликт", status: 409, detail }),
        );
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Запуск проверок")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Запустить проверки" }));

    expect(await screen.findByText(detail)).toBeInTheDocument();
  });

  it("shows failed run error in the history table", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, [
          checkRun({
            id: "run-fail",
            checkType: "glossary",
            status: "failed",
            error: "Таймаут проверки",
          }),
        ]);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Таймаут проверки")).toBeInTheDocument();
  });

  it("shows mandatory and advisory finding counts when done", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, [
          checkRun({
            id: "run-done",
            checkType: "typography",
            status: "done",
            findingCounts: { mandatory: 2, advisory: 1 },
          }),
        ]);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Журнал прогонов")).toBeInTheDocument();
    expect(screen.getAllByText("Обязательных: 2 · Рекомендаций: 1").length).toBeGreaterThanOrEqual(2);
  });

  it("requests passport on mount", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === runsPath && input.method === "GET") {
        return jsonResponse(200, []);
      }
      return jsonResponse(404, { status: 404 });
    });
    renderPanel(fetchMock);

    expect(await screen.findByText("Журнал прогонов")).toBeInTheDocument();
    await waitFor(() => {
      expect(
        fetchMock.mock.calls.some(
          ([req]) =>
            (req as Request).method === "GET" && new URL((req as Request).url).pathname === runsPath,
        ),
      ).toBe(true);
    });
  });
});