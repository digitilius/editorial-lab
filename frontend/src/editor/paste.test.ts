// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { describe, expect, it } from "vitest";

import { BLOCK_ID_PATTERN } from "./contract";
import { getTextEditorExtensions } from "./extensions";
import { fromDocument, toDocument } from "./mapping";
import { looksLikeMarkdown } from "./paste";

const ORIGINAL_ID = "b_original01";
const MEDIA_ID = "6f1c0000-0000-4000-8000-000000000001";

function createEditor(): Editor {
  return new Editor({
    extensions: getTextEditorExtensions(),
    content: fromDocument({
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: ORIGINAL_ID },
          content: [{ type: "text", text: "Original" }],
        },
      ],
    }),
  });
}

function expectContract(editor: Editor): void {
  const document = toDocument(editor.getJSON());
  expect(() => fromDocument(document)).not.toThrow();

  const ids: string[] = [];
  editor.state.doc.descendants((node) => {
    if (node.type.spec.attrs?.blockId === undefined) return;
    expect(node.attrs.blockId).toMatch(BLOCK_ID_PATTERN);
    ids.push(node.attrs.blockId as string);
  });
  expect(new Set(ids).size).toBe(ids.length);
}

function clipboardEvent(text: string, html = ""): ClipboardEvent {
  return {
    clipboardData: {
      getData: (type: string) => {
        if (type === "text/html") return html;
        if (type === "text/plain") return text;
        return "";
      },
    },
  } as ClipboardEvent;
}

function pasteHTML(editor: Editor, html: string, replaceSelection = true): void {
  if (replaceSelection) editor.commands.selectAll();
  expect(editor.view.pasteHTML(html, clipboardEvent("", html))).toBe(true);
  expectContract(editor);
}

function pasteText(editor: Editor, text: string): void {
  editor.commands.selectAll();
  expect(editor.view.pasteText(text, clipboardEvent(text))).toBe(true);
  expectContract(editor);
}

function descendants(editor: Editor, type?: string): ProseMirrorNode[] {
  const result: ProseMirrorNode[] = [];
  editor.state.doc.descendants((node) => {
    if (!type || node.type.name === type) result.push(node);
  });
  return result;
}

function textBlock(editor: Editor, text: string): ProseMirrorNode | undefined {
  return descendants(editor).find((node) => node.isTextblock && node.textContent === text);
}

function topLevelTypes(editor: Editor): string[] {
  return editor.state.doc.content.content.map((node) => node.type.name);
}

describe("looksLikeMarkdown", () => {
  it.each([
    "# Heading",
    "###### Heading",
    "- item",
    "* item",
    "+ item",
    "2. item",
    "2) item",
    "> quote",
    "```ts\nconst x = 1;\n```",
    "Name | Value\n--- | ---\na | b",
    "| Name | Value |\n| --- | --- |\n| a | b |",
    "Some **bold** text",
    "[example](https://example.com)",
    "[email](mailto:editor@example.com)",
  ])("recognizes markdown in %j", (text) => {
    expect(looksLikeMarkdown(text)).toBe(true);
  });

  it.each([
    "Plain text",
    "First line\nSecond line",
    "#not-a-heading",
    "1 item",
    "[example](ftp://example.com)",
    "[example](javascript:alert(1))",
    "Name | Value\nnot a separator\na | b",
    "2 * 3",
  ])("does not recognize plain text in %j", (text) => {
    expect(looksLikeMarkdown(text)).toBe(false);
  });
});

describe("ContractPaste HTML", () => {
  it("assigns a fresh id to a copied block and preserves the original id", () => {
    const editor = createEditor();
    try {
      editor.commands.setTextSelection(1);
      pasteHTML(
        editor,
        `<p data-pm-slice="0 0 []" blockId="${ORIGINAL_ID}" data-block-id="${ORIGINAL_ID}">Copied</p>`,
        false,
      );

      expect(textBlock(editor, "Original")?.attrs.blockId).toBe(ORIGINAL_ID);
      const copiedId = textBlock(editor, "Copied")?.attrs.blockId;
      expect(copiedId).toMatch(BLOCK_ID_PATTERN);
      expect(copiedId).not.toBe(ORIGINAL_ID);
    } finally {
      editor.destroy();
    }
  });

  it("removes unsafe links and keeps http, https, and mailto links", () => {
    const editor = createEditor();
    try {
      pasteHTML(
        editor,
        '<p><a href="javascript:alert(1)" target="_blank">bad</a>' +
          '<a href="https://example.com" target="_blank">secure</a>' +
          '<a href="http://example.com">web</a>' +
          '<a href="mailto:editor@example.com">mail</a></p>',
      );

      const texts = descendants(editor, "text");
      const bad = texts.find((node) => node.text === "bad");
      expect(bad?.marks.some((mark) => mark.type.name === "link")).toBe(false);
      for (const [text, href] of [
        ["secure", "https://example.com"],
        ["web", "http://example.com"],
        ["mail", "mailto:editor@example.com"],
      ]) {
        const link = texts.find((node) => node.text === text)?.marks[0];
        expect(link?.type.name).toBe("link");
        expect(link?.attrs.href).toBe(href);
      }
    } finally {
      editor.destroy();
    }
  });

  it("drops a foreign image without a media id", () => {
    const editor = createEditor();
    try {
      pasteHTML(editor, '<p>Before</p><img src="https://example.com/a.png"><p>After</p>');

      expect(descendants(editor, "image")).toHaveLength(0);
      expect(descendants(editor, "figure")).toHaveLength(0);
      expect(editor.state.doc.textContent).toBe("BeforeAfter");
    } finally {
      editor.destroy();
    }
  });

  it("turns a figure with a foreign image into its caption paragraph", () => {
    const editor = createEditor();
    try {
      pasteHTML(
        editor,
        '<figure><img src="https://example.com/a.png"><figcaption>Caption</figcaption></figure>',
      );

      expect(descendants(editor, "figure")).toHaveLength(0);
      expect(descendants(editor, "image")).toHaveLength(0);
      expect(textBlock(editor, "Caption")?.type.name).toBe("paragraph");
    } finally {
      editor.destroy();
    }
  });

  it("keeps a figure whose image has a valid media id", () => {
    const editor = createEditor();
    try {
      pasteHTML(
        editor,
        `<figure><img data-media-id="${MEDIA_ID}" alt="Alt"><figcaption>Caption</figcaption></figure>`,
      );

      expect(descendants(editor, "figure")).toHaveLength(1);
      expect(descendants(editor, "image")[0]?.attrs.mediaId).toBe(MEDIA_ID);
      expect(textBlock(editor, "Caption")?.type.name).toBe("figcaption");
    } finally {
      editor.destroy();
    }
  });

  it("maps h5 and h6 to valid paragraphs", () => {
    const editor = createEditor();
    try {
      pasteHTML(editor, "<h5>Five</h5><h6>Six</h6>");

      expect(textBlock(editor, "Five")?.type.name).toBe("paragraph");
      expect(textBlock(editor, "Six")?.type.name).toBe("paragraph");
    } finally {
      editor.destroy();
    }
  });

  it("drops non-contract table attributes and unsupported inline markup", () => {
    const editor = createEditor();
    try {
      pasteHTML(
        editor,
        '<table style="width:100%" align="center"><tbody>' +
          '<tr><th style="text-align:right" align="right">Head</th></tr>' +
          '<tr><td align="right"><u>under</u><span style="color:red">span</span></td></tr>' +
          "</tbody></table>",
      );

      const output = toDocument(editor.getJSON()) as JSONContent;
      const table = output.content?.[0];
      const header = table?.content?.[0]?.content?.[0];
      const cell = table?.content?.[1]?.content?.[0];
      expect(table?.attrs).not.toHaveProperty("align");
      expect(table?.attrs).not.toHaveProperty("style");
      expect(header?.attrs).not.toHaveProperty("align");
      expect(cell?.attrs).not.toHaveProperty("align");
      expect(cell?.content?.[0]?.content?.map((node) => node.text).join("")).toBe("underspan");
    } finally {
      editor.destroy();
    }
  });
});

describe("ContractPaste markdown and plain text", () => {
  it("parses a heading, list, code block, and GFM table", () => {
    const editor = createEditor();
    try {
      pasteText(
        editor,
        "# Heading\n\n- one\n- two\n\n```ts\nconst x = 1;\n```\n\n" +
          "| Name | Value |\n| --- | --- |\n| a | b |",
      );

      expect(topLevelTypes(editor)).toEqual(["heading", "bulletList", "codeBlock", "table"]);
      expect(descendants(editor, "heading")[0]?.attrs.level).toBe(1);
      expect(descendants(editor, "tableHeader")).toHaveLength(2);
      expect(descendants(editor, "tableCell")).toHaveLength(2);
      expect(descendants(editor, "codeBlock")[0]?.textContent).toBe("const x = 1;");
    } finally {
      editor.destroy();
    }
  });

  it("normalizes deep headings and drops markdown images and HTML tags", () => {
    const editor = createEditor();
    try {
      pasteText(
        editor,
        "##### Five\n\n###### Six\n\n![alt](https://example.com/a.png)\n\n" +
          '<figure><img src="https://example.com/a.png"><figcaption>Caption</figcaption></figure>\n\n' +
          "<div>HTML text</div>",
      );

      expect(descendants(editor, "image")).toHaveLength(0);
      expect(descendants(editor, "figure")).toHaveLength(0);
      expect(textBlock(editor, "Five")?.type.name).toBe("paragraph");
      expect(textBlock(editor, "Six")?.type.name).toBe("paragraph");
      expect(editor.state.doc.textContent).not.toContain("<div>");
      expect(editor.state.doc.textContent).not.toContain("<img");
      expect(editor.state.doc.textContent).toContain("HTML text");
    } finally {
      editor.destroy();
    }
  });

  it("removes unsafe markdown links without losing their text", () => {
    const editor = createEditor();
    try {
      pasteText(editor, "[bad](javascript:alert(1)) and [good](https://example.com)");

      const texts = descendants(editor, "text");
      const bad = texts.find((node) => node.text?.includes("bad"));
      const good = texts.find((node) => node.text?.includes("good"));
      expect(bad?.marks.some((mark) => mark.type.name === "link")).toBe(false);
      expect(good?.marks[0]?.attrs.href).toBe("https://example.com");
    } finally {
      editor.destroy();
    }
  });

  it("uses the default plain-text paste to create paragraphs", () => {
    const editor = createEditor();
    try {
      pasteText(editor, "First line\nSecond line\nThird line");

      expect(topLevelTypes(editor)).toEqual(["paragraph", "paragraph", "paragraph"]);
      expect(editor.state.doc.content.content.map((node) => node.textContent)).toEqual([
        "First line",
        "Second line",
        "Third line",
      ]);
    } finally {
      editor.destroy();
    }
  });
});
