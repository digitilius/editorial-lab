// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import { Editor, getSchema } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import { BLOCK_ID_PATTERN } from "./contract.ts";
import { getTextEditorExtensions } from "./extensions.ts";

const FIXTURES_DIR = path.join(
  fileURLToPath(import.meta.url),
  "../../../../backend/src/test/resources/documents",
);

function loadFixture(name: string): unknown {
  return JSON.parse(readFileSync(path.join(FIXTURES_DIR, name), "utf8"));
}

function paragraphBlockIds(doc: {
  content?: { type?: string; attrs?: { blockId?: string }; content?: unknown[] }[];
}): string[] {
  const ids: string[] = [];
  const walk = (nodes: unknown[]) => {
    for (const node of nodes) {
      if (typeof node !== "object" || node === null) continue;
      const typed = node as { type?: string; attrs?: { blockId?: string }; content?: unknown[] };
      if (typed.type === "paragraph" && typed.attrs?.blockId) {
        ids.push(typed.attrs.blockId);
      }
      if (typed.content) {
        walk(typed.content);
      }
    }
  };
  if (doc.content) {
    walk(doc.content);
  }
  return ids;
}

function createEditor(content: unknown, undoRedo = false) {
  return new Editor({
    extensions: getTextEditorExtensions({ uniqueBlockId: true, undoRedo }),
    content: content as object,
  });
}

describe("UniqueBlockId", () => {
  it("fixes duplicate block ids keeping the first occurrence", () => {
    const editor = createEditor(loadFixture("duplicate-block-ids.json"));
    try {
      editor.commands.insertContent("!");
      const ids = paragraphBlockIds(editor.getJSON());
      expect(ids).toHaveLength(2);
      expect(ids[0]).toBe("b_dup0000001");
      expect(ids[1]).not.toBe("b_dup0000001");
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
    } finally {
      editor.destroy();
    }
  });

  it("assigns block id to paragraph missing one on doc change", () => {
    const editor = createEditor(loadFixture("split-paragraph.json"));
    try {
      editor.commands.insertContent("!");
      const ids = paragraphBlockIds(editor.getJSON());
      expect(ids[0]).toBe("b_left000001");
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
      expect(ids[1]).not.toBe("b_left000001");
    } finally {
      editor.destroy();
    }
  });

  it("keeps left block id on paragraph split and assigns a new id to the right part", () => {
    const editor = createEditor({
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_split00001" },
          content: [{ type: "text", text: "Hello world" }],
        },
      ],
    });
    try {
      editor.commands.setTextSelection(6);
      editor.commands.splitBlock();
      const ids = paragraphBlockIds(editor.getJSON());
      expect(ids).toHaveLength(2);
      expect(ids[0]).toBe("b_split00001");
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
      expect(ids[1]).not.toBe("b_split00001");
    } finally {
      editor.destroy();
    }
  });

  it("generates unique ids matching the pattern", () => {
    const schema = getSchema(getTextEditorExtensions({ uniqueBlockId: true }));
    const doc = schema.nodeFromJSON(loadFixture("duplicate-block-ids.json"));
    const editor = new Editor({
      extensions: getTextEditorExtensions({ uniqueBlockId: true }),
      content: doc.toJSON(),
    });
    try {
      editor.commands.insertContent("?");
      const allIds: string[] = [];
      editor.state.doc.descendants((node) => {
        if (node.attrs.blockId) {
          allIds.push(node.attrs.blockId as string);
        }
      });
      expect(allIds.every((id) => BLOCK_ID_PATTERN.test(id))).toBe(true);
      expect(new Set(allIds).size).toBe(allIds.length);
    } finally {
      editor.destroy();
    }
  });

  it("undo restores block ids from before the change", () => {
    const editor = createEditor(loadFixture("duplicate-block-ids.json"), true);
    try {
      const beforeIds = paragraphBlockIds(editor.getJSON());
      editor.commands.insertContent("!");
      const afterFixIds = paragraphBlockIds(editor.getJSON());
      expect(afterFixIds[0]).toBe("b_dup0000001");
      expect(afterFixIds[1]).not.toBe(beforeIds[1]);

      expect(editor.commands.undo()).toBe(true);
      const undoneIds = paragraphBlockIds(editor.getJSON());
      expect(undoneIds).toEqual(beforeIds);
    } finally {
      editor.destroy();
    }
  });
});