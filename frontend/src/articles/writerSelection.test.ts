// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, getSchema, type JSONContent } from "@tiptap/core";
import { afterEach, describe, expect, it } from "vitest";

import { fromDocument, getTextEditorExtensions } from "../editor";
import { extractWriterAttachedSelection } from "./writerSelection";

const editors: Editor[] = [];
const schema = getSchema(getTextEditorExtensions());

function paragraph(blockId: string, text: string): JSONContent {
  return {
    type: "paragraph",
    attrs: { blockId },
    content: [{ type: "text", text }],
  };
}

function createEditor(content: JSONContent): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content: fromDocument(content),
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

describe("extractWriterAttachedSelection", () => {
  it("collects multiple block refs in document order", () => {
    const doc: JSONContent = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        paragraph("b_block00001", "First paragraph."),
        paragraph("b_block00002", "Second paragraph."),
      ],
    };
    const editor = createEditor(doc);
    const pm = schema.nodeFromJSON(fromDocument(doc));
    let from = 1;
    let to = 1;
    pm.descendants((node, pos) => {
      if (node.attrs.blockId === "b_block00001") {
        from = pos + 1;
      }
      if (node.attrs.blockId === "b_block00002") {
        to = pos + node.nodeSize - 1;
      }
    });
    editor.commands.setTextSelection({ from, to });

    const attached = extractWriterAttachedSelection(editor);
    expect(attached).not.toBeNull();
    expect(attached!.blockRefs).toEqual(["b_block00001", "b_block00002"]);
    expect(attached!.quote).toContain("First");
    expect(attached!.quote).toContain("Second");
    expect(attached!.anchor).toBeNull();
  });
});