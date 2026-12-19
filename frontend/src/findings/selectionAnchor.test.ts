// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, getSchema, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { afterEach, describe, expect, it } from "vitest";

import { fromDocument, getTextEditorExtensions } from "../editor";
import { syntheticDocument } from "./mockFindings";
import { extractSelectionAnchor } from "./selectionAnchor";

const editorJson = fromDocument(syntheticDocument);
const pmDoc = getSchema(getTextEditorExtensions()).nodeFromJSON(editorJson);
const editors: Editor[] = [];

function findBlock(blockId: string): { pos: number; node: ProseMirrorNode } {
  let result: { pos: number; node: ProseMirrorNode } | undefined;
  pmDoc.descendants((node, pos) => {
    if (node.attrs.blockId === blockId) result = { pos, node };
  });
  if (!result) throw new Error(`Missing block ${blockId}`);
  return result;
}

function docPosition(blockId: string, offset: number): number {
  return findBlock(blockId).pos + 1 + offset;
}

function createEditor(content: JSONContent = editorJson): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content,
    editable: true,
  });
  editors.push(editor);
  return editor;
}

afterEach(() => {
  for (const editor of editors.splice(0)) {
    editor.destroy();
  }
});

describe("extractSelectionAnchor", () => {
  it("returns null for an empty selection", () => {
    const editor = createEditor();
    editor.commands.setTextSelection({ from: 1, to: 1 });
    expect(extractSelectionAnchor(editor)).toBeNull();
  });

  it("maps a single-block selection to offsets and quote", () => {
    const blockId = "b_para000001";
    const editor = createEditor();
    editor.commands.setTextSelection({
      from: docPosition(blockId, 7),
      to: docPosition(blockId, 16),
    });
    expect(extractSelectionAnchor(editor)).toEqual({
      blockId,
      start: 7,
      end: 16,
      quote: "marked 😀",
    });
  });

  it("handles hardBreak boundaries like anchor resolution", () => {
    const blockId = "b_para000001";
    const editor = createEditor();
    editor.commands.setTextSelection({
      from: docPosition(blockId, 16),
      to: docPosition(blockId, 17),
    });
    expect(extractSelectionAnchor(editor)).toEqual({
      blockId,
      start: 16,
      end: 17,
      quote: "\n",
    });
  });

  it("returns null when the selection spans multiple text blocks", () => {
    const multiBlock: JSONContent = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_first00001" },
          content: [{ type: "text", text: "First" }],
        },
        {
          type: "paragraph",
          attrs: { blockId: "b_second0002" },
          content: [{ type: "text", text: "Second" }],
        },
      ],
    };
    const editor = createEditor(fromDocument(multiBlock));
    editor.commands.setTextSelection({ from: 2, to: 14 });
    expect(extractSelectionAnchor(editor)).toBeNull();
  });
});