// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { afterEach, describe, expect, it } from "vitest";

import { getTextEditorExtensions } from "./extensions";
import { toDocument } from "./mapping";

const editors: Editor[] = [];

function documentWith(block: JSONContent): JSONContent {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [block],
  };
}

function emptyParagraph(): JSONContent {
  return documentWith({ type: "paragraph", attrs: { blockId: "b_autolink001" } });
}

function createEditor(content: JSONContent = emptyParagraph()): Editor {
  const editor = new Editor({ extensions: getTextEditorExtensions(), content });
  editors.push(editor);
  return editor;
}

function typeText(editor: Editor, text: string): void {
  editor.view.dispatch(editor.state.tr.insertText(text, 1));
  expect(() => toDocument(editor.getJSON())).not.toThrow();
}

function textNodes(editor: Editor): ProseMirrorNode[] {
  const result: ProseMirrorNode[] = [];
  editor.state.doc.descendants((node) => {
    if (node.isText) result.push(node);
  });
  return result;
}

function expectLink(editor: Editor, text: string, href: string): void {
  const node = textNodes(editor).find((candidate) => candidate.text === text);
  expect(
    node?.marks.some((mark) => mark.type.name === "link" && mark.attrs.href === href),
  ).toBe(true);
}

function pasteText(editor: Editor, text: string): void {
  const event = {
    clipboardData: {
      getData: (type: string) => (type === "text/plain" ? text : ""),
    },
  } as ClipboardEvent;
  expect(editor.view.pasteText(text, event)).toBe(true);
  expect(() => toDocument(editor.getJSON())).not.toThrow();
}

afterEach(() => {
  for (const editor of editors.splice(0)) editor.destroy();
});

describe("LinkMark autolink", () => {
  it("links a typed https URL", () => {
    const editor = createEditor();

    typeText(editor, "see https://example.com ");

    expectLink(editor, "https://example.com", "https://example.com");
  });

  it("links a bare domain with the default http protocol", () => {
    const editor = createEditor();

    typeText(editor, "www.example.org ");

    expectLink(editor, "www.example.org", "http://www.example.org");
  });

  it("links a bare email with a contract mailto href", () => {
    const editor = createEditor();

    typeText(editor, "editor@example.org ");

    expectLink(editor, "editor@example.org", "mailto:editor@example.org");
  });

  it("does not link javascript text", () => {
    const editor = createEditor();

    typeText(editor, "javascript:alert(1) ");

    expect(textNodes(editor).every((node) => node.marks.length === 0)).toBe(true);
  });

  it("links a URL pasted over a selection", () => {
    const editor = createEditor(
      documentWith({
        type: "paragraph",
        attrs: { blockId: "b_autolink002" },
        content: [{ type: "text", text: "selected" }],
      }),
    );
    editor.commands.setTextSelection({ from: 1, to: 9 });

    pasteText(editor, "https://example.com");

    expectLink(editor, "selected", "https://example.com");
  });

  it("does not autolink inside a code block", () => {
    const editor = createEditor(
      documentWith({ type: "codeBlock", attrs: { blockId: "b_autolink003" } }),
    );

    typeText(editor, "https://example.com ");

    expect(textNodes(editor).every((node) => node.marks.length === 0)).toBe(true);
  });
});
