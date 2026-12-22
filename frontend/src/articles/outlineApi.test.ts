// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "../api/problem";
import {
  addChildItem,
  addRootItem,
  deleteItem,
  getOutline,
  hasBlankItemWithNonBlankDescendant,
  isStaleOutlineRevision,
  moveItemDown,
  moveItemUp,
  outlineMutationErrorMessage,
  pruneBlankItems,
  putOutline,
  setItemText,
  stripClientOnlyFields,
} from "./outlineApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const outlinePath = `/api/v1/articles/${articleId}/outline`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("outlineMutationErrorMessage", () => {
  it("maps status codes to Russian messages", () => {
    expect(outlineMutationErrorMessage(new ApiError(403, { title: "Forbidden" }))).toBe(
      "Недостаточно прав",
    );
    expect(outlineMutationErrorMessage(new ApiError(404, { title: "Not found" }))).toBe(
      "Материал или план не найден",
    );
    expect(outlineMutationErrorMessage(new TypeError("network"))).toBe("Нет связи с сервером");
    expect(
      outlineMutationErrorMessage(
        new ApiError(400, { title: "Bad", detail: "items[0].text must not be blank" }),
      ),
    ).toBe("Не удалось сохранить план: items[0].text must not be blank");
  });
});

describe("isStaleOutlineRevision", () => {
  it("treats any 409 as stale revision conflict", () => {
    expect(isStaleOutlineRevision(new ApiError(409, { code: "STALE_REVISION" }))).toBe(true);
    expect(isStaleOutlineRevision(new ApiError(409, { code: "CONFLICT" }))).toBe(true);
    expect(isStaleOutlineRevision(new ApiError(400, { code: "STALE_REVISION" }))).toBe(false);
  });
});

describe("outline tree helpers", () => {
  const sample = [
    { id: "a", text: "One", children: [{ id: "b", text: "Two", children: [] }] },
    { id: "c", text: "Three", children: [] },
  ];

  it("updates text at path", () => {
    const next = setItemText(sample, [0, 0], "Updated");
    expect(next[0]!.children![0]!.text).toBe("Updated");
  });

  it("adds root and child items", () => {
    const withRoot = addRootItem(sample);
    expect(withRoot).toHaveLength(3);
    const withChild = addChildItem(sample, [1]);
    expect(withChild[1]!.children).toHaveLength(1);
  });

  it("deletes subtree", () => {
    const next = deleteItem(sample, [0]);
    expect(next).toHaveLength(1);
    expect(next[0]!.id).toBe("c");
  });

  it("moves among siblings", () => {
    const up = moveItemUp(sample, [1]);
    expect(up[0]!.id).toBe("c");
    const down = moveItemDown(up, [0]);
    expect(down[1]!.id).toBe("c");
  });

  it("prunes blank leaves and strips put payload", () => {
    const items = [{ text: "  keep  ", children: [{ text: "   ", children: [] }] }];
    expect(pruneBlankItems(items)).toEqual([{ text: "  keep  ", children: [] }]);
    expect(hasBlankItemWithNonBlankDescendant(items)).toBe(false);
    expect(
      hasBlankItemWithNonBlankDescendant([{ text: "", children: [{ text: "child", children: [] }] }]),
    ).toBe(true);
    expect(stripClientOnlyFields([{ id: "x", text: " a ", children: [] }])).toEqual([
      { id: "x", text: "a", children: [] },
    ]);
  });
});

describe("outline API calls", () => {
  it("gets outline", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("GET");
      expect(new URL(input.url).pathname).toBe(outlinePath);
      return jsonResponse(200, { revision: 0, items: [] });
    });
    vi.stubGlobal("fetch", fetchMock);

    const outline = await getOutline(articleId);
    expect(outline.items).toEqual([]);
  });

  it("puts outline with revision and items", async () => {
    const fetchMock = vi.fn(async (input: Request) => {
      expect(input.method).toBe("PUT");
      expect(new URL(input.url).pathname).toBe(outlinePath);
      expect(await input.clone().json()).toEqual({
        revision: 2,
        thesis: "T",
        items: [{ id: "n1", text: "Point", children: [] }],
      });
      return jsonResponse(200, {
        revision: 3,
        thesis: "T",
        items: [{ id: "n1", text: "Point", children: [] }],
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const saved = await putOutline(articleId, {
      revision: 2,
      thesis: "T",
      items: [{ id: "n1", text: "Point", children: [] }],
    });
    expect(saved.revision).toBe(3);
  });
});