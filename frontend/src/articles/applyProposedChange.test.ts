// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, type JSONContent } from "@tiptap/core";
import { afterEach, describe, expect, it } from "vitest";

import type { components } from "../api/schema";
import { fromDocument, getTextEditorExtensions } from "../editor";
import { applyProposedChange } from "./applyProposedChange";

const BLOCK_ID = "b_p1a0000002";
const VERSION_RANDOM = "00000000-0000-4000-8000-111111111111";

const paragraphDoc = (text: string): JSONContent => ({
  type: "doc",
  attrs: { schemaVersion: 1 },
  content: [
    {
      type: "paragraph",
      attrs: { blockId: BLOCK_ID },
      content: [{ type: "text", text }],
    },
  ],
});

const editors: Editor[] = [];

function createEditor(content: JSONContent): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content: fromDocument(content),
    editable: true,
  });
  editors.push(editor);
  return editor;
}

function proposal(
  quote: string,
  replacement: components["schemas"]["document.schema"],
  versionId = VERSION_RANDOM,
): components["schemas"]["ProposedChange"] {
  const start = "В тексте KRaft упомянут.".indexOf(quote);
  const end = start + quote.length;
  return {
    anchors: [
      {
        versionId,
        blockId: BLOCK_ID,
        start,
        end,
        quote,
        status: "exact",
      },
    ],
    replacement,
  };
}

function replacementParagraph(
  text: string,
  marks?: Array<{ type: "italic" | "bold" }>,
): components["schemas"]["document.schema"] {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: "b_repl000001" },
        content: [{ type: "text", text, ...(marks ? { marks } : {}) }],
      },
    ],
  } as components["schemas"]["document.schema"];
}

function editorPlain(editor: Editor): string {
  return editor.state.doc.textContent;
}

afterEach(() => {
  for (const editor of editors.splice(0)) {
    editor.destroy();
  }
});

describe("applyProposedChange", () => {
  it("applies inline replacement preserving marks", () => {
    const text = "Prefix marked tail";
    const editorJson: JSONContent = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: BLOCK_ID },
          content: [
            { type: "text", text: "Prefix " },
            { type: "text", marks: [{ type: "bold" }], text: "marked" },
            { type: "text", text: " tail" },
          ],
        },
      ],
    };
    const editor = createEditor(editorJson);

    const quote = "marked";
    const start = text.indexOf(quote);
    const result = applyProposedChange(editor, {
      anchors: [
        {
          versionId: VERSION_RANDOM,
          blockId: BLOCK_ID,
          start,
          end: start + quote.length,
          quote,
          status: "exact",
        },
      ],
      replacement: replacementParagraph("bold", [{ type: "italic" }]),
    });
    expect(result).toEqual({ ok: true });
    const para = editor.getJSON().content?.[0] as JSONContent;
    const inline = para.content ?? [];
    expect(inline.some((node) => node.marks?.some((mark) => mark.type === "italic"))).toBe(true);
    expect(editorPlain(editor)).toContain("bold");
  });

  it("replaces KRaft with replacement text", () => {
    const editor = createEditor(paragraphDoc("В тексте KRaft упомянут."));
    const applied = applyProposedChange(
      editor,
      proposal("KRaft", replacementParagraph("CRAFT")),
    );
    expect(applied).toEqual({ ok: true });
    expect(editorPlain(editor)).toBe("В тексте CRAFT упомянут.");
  });

  it("ignores anchor versionId when quote still matches", () => {
    const editor = createEditor(paragraphDoc("В тексте KRaft упомянут."));
    const applied = applyProposedChange(
      editor,
      proposal("KRaft", replacementParagraph("CRAFT"), VERSION_RANDOM),
    );
    expect(applied).toEqual({ ok: true });
    expect(editorPlain(editor)).toContain("CRAFT");
  });

  it("returns unresolvedAnchor on quote mismatch", () => {
    const editor = createEditor(paragraphDoc("В тексте KRaft упомянут."));
    const applied = applyProposedChange(
      editor,
      proposal("missing", replacementParagraph("X")),
    );
    expect(applied).toEqual({ ok: false, reason: "unresolvedAnchor" });
    expect(editorPlain(editor)).toContain("KRaft");
  });

  it("deletes the range when replacement is empty", () => {
    const editor = createEditor(paragraphDoc("В тексте KRaft упомянут."));
    const applied = applyProposedChange(
      editor,
      proposal("KRaft", {
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [{ type: "paragraph", attrs: { blockId: "b_empty0001" }, content: [] }],
      } as unknown as components["schemas"]["document.schema"]),
    );
    expect(applied).toEqual({ ok: true });
    expect(editorPlain(editor)).toBe("В тексте  упомянут.");
  });

  it("replaces whole block when range spans full block and replacement is multi-block", () => {
    const editor = createEditor(paragraphDoc("Whole block"));
    const applied = applyProposedChange(editor, {
      anchors: [
        {
          versionId: VERSION_RANDOM,
          blockId: BLOCK_ID,
          start: 0,
          end: "Whole block".length,
          quote: "Whole block",
          status: "exact",
        },
      ],
      replacement: {
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_new0000001" },
            content: [{ type: "text", text: "Line one" }],
          },
          {
            type: "paragraph",
            attrs: { blockId: "b_new0000002" },
            content: [{ type: "text", text: "Line two" }],
          },
        ],
      } as components["schemas"]["document.schema"],
    });
    expect(applied).toEqual({ ok: true });
    expect(editorPlain(editor)).toBe("Line oneLine two");
  });

  it("falls back to spaced plain text for partial multi-block replacement", () => {
    const editor = createEditor(paragraphDoc("Before KRaft after"));
    const start = "Before KRaft after".indexOf("KRaft");
    const applied = applyProposedChange(
      editor,
      {
        anchors: [
          {
            versionId: VERSION_RANDOM,
            blockId: BLOCK_ID,
            start,
            end: start + "KRaft".length,
            quote: "KRaft",
            status: "exact",
          },
        ],
        replacement: {
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_a000000001" },
            content: [{ type: "text", text: "One" }],
          },
          {
            type: "paragraph",
            attrs: { blockId: "b_b000000001" },
            content: [{ type: "text", text: "Two" }],
          },
        ],
        } as components["schemas"]["document.schema"],
      },
    );
    expect(applied).toEqual({ ok: true });
    expect(editorPlain(editor)).toBe("Before One Two after");
  });
});