// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import { OutlinePanel } from "./OutlinePanel";

const articleId = "00000000-0000-4000-8000-000000000135";
const outlinePath = `/api/v1/articles/${articleId}/outline`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, problem: Record<string, unknown>) =>
  new Response(JSON.stringify(problem), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

function renderPanel(
  props: { canMutate?: boolean } = {},
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  const view = render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <OutlinePanel articleId={articleId} {...props} />
      </QueryClientProvider>
    </MantineProvider>,
  );
  return { queryClient, ...view };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("OutlinePanel", () => {
  it("shows empty state", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === outlinePath) {
          return jsonResponse(200, { revision: 0, items: [] });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel();

    expect(await screen.findByTestId("writer-outline-empty")).toHaveTextContent(
      "План пока не составлен",
    );
  });

  it("renders nested items", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === outlinePath) {
          return jsonResponse(200, {
            revision: 1,
            items: [
              { id: "root", text: "Раздел", children: [{ id: "child", text: "Подпункт", children: [] }] },
            ],
          });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel();

    expect(await screen.findByTestId("outline-item-root")).toHaveValue("Раздел");
    expect(screen.getByTestId("outline-item-child")).toHaveValue("Подпункт");
  });

  it("saves edits with revision and preserved ids", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === outlinePath && input.method === "GET") {
        return jsonResponse(200, {
          revision: 0,
          items: [{ id: "n1", text: "Old", children: [] }],
        });
      }
      if (path === outlinePath && input.method === "PUT") {
        const body = await input.clone().json();
        expect(body).toEqual({
          revision: 0,
          items: [{ id: "n1", text: "New text", children: [] }],
        });
        return jsonResponse(200, {
          revision: 1,
          items: [{ id: "n1", text: "New text", children: [] }],
        });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    renderPanel();

    const input = await screen.findByTestId("outline-item-n1");
    await user.clear(input);
    await user.type(input, "New text");
    await user.click(screen.getByTestId("outline-save"));

    await waitFor(() => {
      const puts = fetchMock.mock.calls.filter(
        (call) => call[0] instanceof Request && call[0].method === "PUT",
      );
      expect(puts).toHaveLength(1);
    });
  });

  it("adds, deletes and reorders items before save", async () => {
    let putBody: unknown;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === outlinePath && input.method === "GET") {
        return jsonResponse(200, {
          revision: 0,
          items: [
            { id: "a", text: "A", children: [] },
            { id: "b", text: "B", children: [] },
          ],
        });
      }
      if (path === outlinePath && input.method === "PUT") {
        putBody = await input.clone().json();
        return jsonResponse(200, putBody);
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    renderPanel();

    await screen.findByTestId("outline-item-a");
    await user.click(screen.getByRole("button", { name: "Добавить пункт" }));
    const newItem = await screen.findByTestId("outline-item-2");
    await user.type(newItem, "C");
    await user.click(screen.getAllByRole("button", { name: "Удалить пункт" })[0]!);
    await user.click(screen.getByTestId("outline-save"));

    await waitFor(() => expect(putBody).toBeTruthy());
    const body = putBody as { items: { id?: string; text: string }[] };
    expect(body.items.map((i) => i.text)).toEqual(["B", "C"]);
  });

  it("shows conflict on 409 and supports load vs overwrite", async () => {
    let getCount = 0;
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === outlinePath && input.method === "GET") {
        getCount += 1;
        const revision = getCount >= 2 ? 5 : 0;
        return jsonResponse(200, {
          revision,
          items: [{ id: "n1", text: getCount >= 2 ? "Server" : "Start", children: [] }],
        });
      }
      if (path === outlinePath && input.method === "PUT") {
        const body = await input.clone().json();
        if (body.revision === 0) {
          return problemResponse(409, {
            title: "Конфликт",
            status: 409,
            code: "STALE_REVISION",
          });
        }
        expect(body.revision).toBe(5);
        expect(body.items[0].text).toBe("Local");
        return jsonResponse(200, { revision: 6, items: body.items });
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    renderPanel();

    const input = await screen.findByTestId("outline-item-n1");
    await user.clear(input);
    await user.type(input, "Local");
    await user.click(screen.getByTestId("outline-save"));

    expect(await screen.findByTestId("outline-conflict")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Сохранить мои изменения поверх" }));
    await waitFor(() => {
      expect(screen.queryByTestId("outline-conflict")).not.toBeInTheDocument();
    });
    expect(screen.getByTestId("outline-revision")).toHaveTextContent("Версия плана: 6");
  });

  it("shows remote change notice while dirty", async () => {
    const initial = { revision: 0, items: [{ id: "n1", text: "Start", children: [] }] };
    const fetchMock = vi.fn(async (input: Request) => {
      const path = new URL(input.url).pathname;
      if (path === outlinePath) {
        return jsonResponse(200, initial);
      }
      return jsonResponse(404, { title: "Not found", status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const user = userEvent.setup();
    const { queryClient } = renderPanel();

    const input = await screen.findByTestId("outline-item-n1");
    await user.type(input, " edited");

    initial.revision = 2;
    initial.items = [{ id: "n1", text: "Server newer", children: [] }];
    await queryClient.invalidateQueries({ queryKey: queryKeys.outlineAll(articleId) });

    expect(await screen.findByTestId("outline-remote-changed")).toBeInTheDocument();
    expect(screen.getByTestId("outline-item-n1")).toHaveValue("Start edited");

    await user.click(screen.getByRole("button", { name: "Загрузить актуальный план" }));
    await waitFor(() => expect(screen.getByTestId("outline-item-n1")).toHaveValue("Server newer"));
  });

  it("hides mutate controls when read-only", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: Request) => {
        if (new URL(input.url).pathname === outlinePath) {
          return jsonResponse(200, { revision: 0, items: [{ id: "n1", text: "RO", children: [] }] });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderPanel({ canMutate: false });

    await screen.findByTestId("outline-item-n1");
    expect(screen.queryByTestId("outline-save")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Добавить пункт" })).not.toBeInTheDocument();
    expect(screen.getByTestId("outline-item-n1")).toHaveAttribute("readonly");
  });
});