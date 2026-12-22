// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { blockTexts, VersionDiffView } from "./VersionDiffView";

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function doc(content: unknown[]) {
  return { type: "doc", attrs: { schemaVersion: 1 }, content };
}

describe("blockTexts", () => {
  it("collects text from block nodes by blockId", () => {
    const map = blockTexts(
      doc([
        {
          type: "paragraph",
          attrs: { blockId: "b_aaaaaaaa01" },
          content: [{ type: "text", text: "Привет мир" }],
        },
        {
          type: "heading",
          attrs: { blockId: "b_aaaaaaaa02", level: 2 },
          content: [{ type: "text", text: "Заголовок" }],
        },
      ]),
    );
    expect(map.get("b_aaaaaaaa01")).toEqual({ type: "paragraph", text: "Привет мир" });
    expect(map.get("b_aaaaaaaa02")).toEqual({ type: "heading", text: "Заголовок" });
  });

  it("maps text blocks and containers with their text lines", () => {
    const map = blockTexts(
      doc([
        {
          type: "bulletList",
          attrs: { blockId: "b_list000001" },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_item000001" },
              content: [
                {
                  type: "paragraph",
                  attrs: { blockId: "b_para000001" },
                  content: [{ type: "text", text: "Пункт" }],
                },
              ],
            },
          ],
        },
      ]),
    );
    expect(map.get("b_list000001")).toEqual({ type: "bulletList", text: "Пункт" });
    expect(map.get("b_item000001")).toEqual({ type: "listItem", text: "Пункт" });
    expect(map.get("b_para000001")).toEqual({ type: "paragraph", text: "Пункт" });
  });

  it("labels horizontalRule and figure", () => {
    const map = blockTexts(
      doc([
        { type: "horizontalRule", attrs: { blockId: "b_hr00000001" } },
        {
          type: "figure",
          attrs: { blockId: "b_fig0000001" },
          content: [
            { type: "image", attrs: { mediaId: "m1", alt: "Схема" } },
            {
              type: "figcaption",
              attrs: { blockId: "b_cap0000001" },
              content: [{ type: "text", text: "Подпись" }],
            },
          ],
        },
      ]),
    );
    expect(map.get("b_hr00000001")).toEqual({ type: "horizontalRule", text: "[линия]" });
    expect(map.get("b_fig0000001")).toEqual({ type: "figure", text: "[рисунок: Схема]" });
    // figcaption is also a direct text block
    expect(map.get("b_cap0000001")).toEqual({ type: "figcaption", text: "Подпись" });
  });
});

function renderView() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <VersionDiffView fromId="v1" toId="v2" onClose={() => {}} />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("VersionDiffView", () => {
  it("renders added/removed/changed/unchanged blocks with texts and authorKind badge", async () => {
    const fromDoc = doc([
      {
        type: "paragraph",
        attrs: { blockId: "b_removed001" },
        content: [{ type: "text", text: "Старый абзац" }],
      },
      {
        type: "paragraph",
        attrs: { blockId: "b_changed001" },
        content: [{ type: "text", text: "Было так" }],
      },
      {
        type: "paragraph",
        attrs: { blockId: "b_same0000001" },
        content: [{ type: "text", text: "Без изменений" }],
      },
    ]);
    const toDoc = doc([
      {
        type: "paragraph",
        attrs: { blockId: "b_added00001" },
        content: [{ type: "text", text: "Новый абзац" }],
      },
      {
        type: "paragraph",
        attrs: { blockId: "b_changed001" },
        content: [{ type: "text", text: "Стало так" }],
      },
      {
        type: "paragraph",
        attrs: { blockId: "b_same0000001" },
        content: [{ type: "text", text: "Без изменений" }],
      },
    ]);

    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input instanceof Request ? input.url : input);
        if (url.includes("/versions/v1/diff/v2")) {
          return jsonResponse(200, {
            from: "v1",
            to: "v2",
            blocks: [
              { blockId: "b_added00001", change: "added", authorKind: "agent" },
              { blockId: "b_removed001", change: "removed" },
              { blockId: "b_changed001", change: "changed", authorKind: "human" },
              { blockId: "b_same0000001", change: "unchanged" },
            ],
          });
        }
        if (url.includes("/versions/v1")) {
          return jsonResponse(200, { id: "v1", number: 1, doc: fromDoc });
        }
        if (url.includes("/versions/v2")) {
          return jsonResponse(200, { id: "v2", number: 2, doc: toDoc });
        }
        return jsonResponse(404, { title: "Not found", status: 404 });
      }),
    );

    renderView();

    expect(await screen.findByText("Результат сравнения")).toBeInTheDocument();
    expect(screen.getAllByText("Добавлено").length).toBeGreaterThan(0);
    expect(screen.getAllByText("Удалено").length).toBeGreaterThan(0);
    expect(screen.getAllByText("Изменено").length).toBeGreaterThan(0);
    expect(screen.getByText("Новый абзац")).toBeInTheDocument();
    expect(screen.getByText("Старый абзац")).toBeInTheDocument();
    expect(screen.getByText("Было так")).toBeInTheDocument();
    expect(screen.getByText("Стало так")).toBeInTheDocument();
    expect(screen.getAllByText("Без изменений").length).toBeGreaterThan(0);
    expect(screen.getByText("Правки агента")).toBeInTheDocument();
    expect(screen.getByText("Правки человека")).toBeInTheDocument();
    // authorKind badges
    expect(screen.getByText("агент")).toBeInTheDocument();
    expect(screen.getByText("человек")).toBeInTheDocument();
    expect(screen.getByTestId("diff-block-author-agent")).toBeInTheDocument();
    expect(screen.getByTestId("diff-block-author-human")).toBeInTheDocument();
  });

  it("shows unavailable placeholder for missing block text", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input instanceof Request ? input.url : input);
        if (url.includes("/diff/")) {
          return jsonResponse(200, {
            from: "v1",
            to: "v2",
            blocks: [{ blockId: "b_missing001", change: "added" }],
          });
        }
        if (url.includes("/versions/")) {
          return jsonResponse(200, { id: "v1", number: 1, doc: doc([]) });
        }
        return jsonResponse(404, {});
      }),
    );

    renderView();
    expect(await screen.findByText("(текст блока недоступен)")).toBeInTheDocument();
  });
});
