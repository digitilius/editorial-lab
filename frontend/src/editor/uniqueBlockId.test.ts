// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, type JSONContent } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import duplicateBlockIdsSource from "../../../backend/src/test/resources/documents/duplicate-block-ids.json?raw";
import splitParagraphSource from "../../../backend/src/test/resources/documents/split-paragraph.json?raw";
import { BLOCK_ID_PATTERN } from "./contract";
import { getTextEditorExtensions } from "./extensions";
import { uniqueBlockIdPreventMeta } from "./uniqueBlockId";

const duplicateBlockIds = JSON.parse(duplicateBlockIdsSource) as JSONContent;
const splitParagraph = JSON.parse(splitParagraphSource) as JSONContent;
const originalId = "b_split00001";

function singleParagraph(text: string): JSONContent {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: originalId },
        content: [{ type: "text", text }],
      },
    ],
  };
}

function createEditor(content: JSONContent): Editor {
  return new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true }),
    content,
  });
}

function paragraphBlockIds(editor: Editor): (string | null)[] {
  const ids: (string | null)[] = [];
  editor.state.doc.descendants((node) => {
    if (node.type.name === "paragraph") {
      ids.push(typeof node.attrs.blockId === "string" ? node.attrs.blockId : null);
    }
  });
  return ids;
}

function changeDocument(editor: Editor): void {
  editor.view.dispatch(editor.state.tr.insertText("!", 1));
}

function splitInTheMiddle(editor: Editor): void {
  editor.commands.setTextSelection(6);
  expect(editor.commands.splitBlock()).toBe(true);
}

describe("UniqueBlockId", () => {
  it("keeps the first duplicate id and replaces the later one on the first doc change", () => {
    const editor = createEditor(duplicateBlockIds);
    try {
      expect(paragraphBlockIds(editor)).toEqual(["b_dup0000001", "b_dup0000001"]);

      changeDocument(editor);

      const ids = paragraphBlockIds(editor);
      expect(ids).toHaveLength(2);
      expect(ids[0]).toBe("b_dup0000001");
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
      expect(ids[1]).not.toBe("b_dup0000001");
    } finally {
      editor.destroy();
    }
  });

  it("assigns an id to a missing paragraph id without changing existing ids", () => {
    const editor = createEditor(splitParagraph);
    try {
      changeDocument(editor);

      const ids = paragraphBlockIds(editor);
      expect(ids).toHaveLength(2);
      expect(ids[0]).toBe("b_left000001");
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
      expect(ids[1]).not.toBe("b_left000001");
    } finally {
      editor.destroy();
    }
  });

  it("keeps the left id and assigns a new valid id to the right part of a split", () => {
    const editor = createEditor(singleParagraph("Hello world"));
    try {
      splitInTheMiddle(editor);

      const ids = paragraphBlockIds(editor);
      expect(ids).toHaveLength(2);
      expect(ids[0]).toBe(originalId);
      expect(ids[1]).toMatch(BLOCK_ID_PATTERN);
      expect(ids[1]).not.toBe(originalId);
    } finally {
      editor.destroy();
    }
  });

  it("keeps ids valid and unique after several splits", () => {
    const editor = createEditor(singleParagraph("abcdefghij"));
    try {
      for (const position of [4, 8, 12]) {
        editor.commands.setTextSelection(position);
        expect(editor.commands.splitBlock()).toBe(true);

        const ids = paragraphBlockIds(editor);
        expect(ids[0]).toBe(originalId);
        expect(ids.every((id) => id !== null && BLOCK_ID_PATTERN.test(id))).toBe(true);
        expect(new Set(ids).size).toBe(ids.length);
      }
      expect(paragraphBlockIds(editor)).toHaveLength(4);
    } finally {
      editor.destroy();
    }
  });

  it("undo after a split restores the original paragraph and its original id", () => {
    const editor = createEditor(singleParagraph("Hello world"));
    try {
      const beforeIds = paragraphBlockIds(editor);
      splitInTheMiddle(editor);
      expect(paragraphBlockIds(editor)).toHaveLength(2);

      expect(editor.commands.undo()).toBe(true);

      expect(paragraphBlockIds(editor)).toEqual(beforeIds);
      expect(editor.state.doc.childCount).toBe(1);
      expect(editor.state.doc.firstChild?.textContent).toBe("Hello world");
    } finally {
      editor.destroy();
    }
  });

  it("leaves a missing id unchanged when block id updates are prevented", () => {
    const editor = createEditor(splitParagraph);
    try {
      const tr = editor.state.tr
        .insertText("!", 1)
        .setMeta(uniqueBlockIdPreventMeta, true);
      editor.view.dispatch(tr);

      expect(paragraphBlockIds(editor)).toEqual(["b_left000001", null]);
    } finally {
      editor.destroy();
    }
  });
});
