// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import { Editor } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import { DocumentMappingError } from "./errors.ts";
import { getTextEditorExtensions } from "./extensions.ts";
import { fromDocument, toDocument } from "./mapping.ts";

const FIXTURES_DIR = path.join(
  fileURLToPath(import.meta.url),
  "../../../../backend/src/test/resources/documents",
);

function loadFixture(name: string): unknown {
  return JSON.parse(readFileSync(path.join(FIXTURES_DIR, name), "utf8"));
}

function roundTripThroughEditor(input: unknown) {
  const validated = fromDocument(input);
  const editor = new Editor({
    extensions: getTextEditorExtensions({ uniqueBlockId: false }),
    content: validated,
  });
  try {
    return toDocument(editor.getJSON());
  } finally {
    editor.destroy();
  }
}

describe("fromDocument / toDocument", () => {
  it.each(["hardbreak-emoji.json", "merge-paragraph.json"])(
    "round-trips fixture %s",
    (file) => {
      const input = loadFixture(file);
      expect(roundTripThroughEditor(input)).toEqual(input);
    },
  );

  it("round-trips document-example without figure", () => {
    const example = loadFixture("document-example.json") as {
      type: "doc";
      attrs: { schemaVersion: 1 };
      content: { type: string }[];
    };
    const input = {
      ...example,
      content: example.content.filter((block) => block.type !== "figure"),
    };
    expect(roundTripThroughEditor(input)).toEqual(input);
  });

  it("round-trips rich hand-written document", () => {
    const input = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "orderedList",
          attrs: { blockId: "b_ordstart03", start: 3 },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_item000001" },
              content: [
                {
                  type: "paragraph",
                  attrs: { blockId: "b_para000001" },
                  content: [{ type: "text", text: "Item three" }],
                },
              ],
            },
          ],
        },
        {
          type: "orderedList",
          attrs: { blockId: "b_ordstart00", start: 0 },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_item000002" },
              content: [
                {
                  type: "paragraph",
                  attrs: { blockId: "b_para000002" },
                  content: [{ type: "text", text: "Zero start" }],
                },
              ],
            },
          ],
        },
        {
          type: "bulletList",
          attrs: { blockId: "b_nested0001" },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_item000003" },
              content: [
                {
                  type: "paragraph",
                  attrs: { blockId: "b_para000003" },
                  content: [{ type: "text", text: "Outer" }],
                },
                {
                  type: "bulletList",
                  attrs: { blockId: "b_nested0002" },
                  content: [
                    {
                      type: "listItem",
                      attrs: { blockId: "b_item000004" },
                      content: [
                        {
                          type: "paragraph",
                          attrs: { blockId: "b_para000004" },
                          content: [{ type: "text", text: "Inner" }],
                        },
                      ],
                    },
                  ],
                },
              ],
            },
          ],
        },
        {
          type: "blockquote",
          attrs: { blockId: "b_quote00001" },
          content: [
            {
              type: "paragraph",
              attrs: { blockId: "b_para000005" },
              content: [{ type: "text", text: "Quoted" }],
            },
            {
              type: "bulletList",
              attrs: { blockId: "b_listinquot" },
              content: [
                {
                  type: "listItem",
                  attrs: { blockId: "b_item000005" },
                  content: [
                    {
                      type: "paragraph",
                      attrs: { blockId: "b_para000006" },
                      content: [{ type: "text", text: "In quote list" }],
                    },
                  ],
                },
              ],
            },
          ],
        },
        {
          type: "codeBlock",
          attrs: { blockId: "b_code000001", language: "typescript" },
          content: [{ type: "text", text: "line1\nline2" }],
        },
        {
          type: "codeBlock",
          attrs: { blockId: "b_code000002" },
          content: [{ type: "text", text: "plain" }],
        },
        {
          type: "paragraph",
          attrs: { blockId: "b_marks00001" },
          content: [
            {
              type: "text",
              marks: [{ type: "bold" }, { type: "code" }],
              text: "bold-code",
            },
            {
              type: "text",
              marks: [
                {
                  type: "link",
                  attrs: { href: "https://example.com", title: "Example" },
                },
              ],
              text: "link",
            },
            {
              type: "text",
              marks: [{ type: "subscript" }],
              text: "sub",
            },
            {
              type: "text",
              marks: [{ type: "superscript" }],
              text: "sup",
            },
            {
              type: "text",
              marks: [{ type: "strike" }],
              text: "strike",
            },
          ],
        },
        { type: "horizontalRule", attrs: { blockId: "b_hr00000001" } },
        { type: "paragraph", attrs: { blockId: "b_empty00001" } },
      ],
    };
    expect(roundTripThroughEditor(input)).toEqual(input);
  });

  it.each([
    ["unknown-node.json", "UNKNOWN_NODE"],
    ["unknown-mark.json", "UNKNOWN_NODE"],
    ["schema-version-2.json", "SCHEMA_VERSION"],
    ["heading-level-7.json", "VALIDATION"],
    ["document-example.json", "UNSUPPORTED_NODE"],
  ] as const)("rejects fixture %s with %s", (file, code) => {
    expect(() => fromDocument(loadFixture(file))).toThrow(DocumentMappingError);
    try {
      fromDocument(loadFixture(file));
    } catch (error) {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe(code);
    }
  });

  it("rejects invalid link href", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_linkbad001" },
            content: [
              {
                type: "text",
                text: "x",
                marks: [{ type: "link", attrs: { href: "javascript:alert(1)" } }],
              },
            ],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });

  it("rejects listItem whose first child is not a paragraph", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "bulletList",
            attrs: { blockId: "b_listbad001" },
            content: [
              {
                type: "listItem",
                attrs: { blockId: "b_itembad001" },
                content: [
                  {
                    type: "heading",
                    attrs: { blockId: "b_hbad00001", level: 2 },
                    content: [{ type: "text", text: "nope" }],
                  },
                ],
              },
            ],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });

  it("rejects extra attribute on node", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_extrablk01", align: "center" },
            content: [{ type: "text", text: "x" }],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });

  it("rejects missing blockId", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: {},
            content: [{ type: "text", text: "x" }],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });

  it("rejects codeBlock with marked text", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "codeBlock",
            attrs: { blockId: "b_codebad001" },
            content: [
              {
                type: "text",
                text: "x",
                marks: [{ type: "bold" }],
              },
            ],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });

  it("rejects empty text", () => {
    expect(() =>
      fromDocument({
        type: "doc",
        attrs: { schemaVersion: 1 },
        content: [
          {
            type: "paragraph",
            attrs: { blockId: "b_emptytxt01" },
            content: [{ type: "text", text: "" }],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });
});

describe("toDocument serialization", () => {
  it("strips link target/rel/class and orderedList type", () => {
    const editorJson = {
      type: "doc",
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_strip00001" },
          content: [
            {
              type: "text",
              text: "link",
              marks: [
                {
                  type: "link",
                  attrs: {
                    href: "https://example.com",
                    target: "_blank",
                    rel: "noopener",
                    class: "x",
                  },
                },
              ],
            },
          ],
        },
        {
          type: "orderedList",
          attrs: { blockId: "b_strip00002", start: 2, type: "a" },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_strip00003" },
              content: [
                {
                  type: "paragraph",
                  attrs: { blockId: "b_strip00004" },
                  content: [{ type: "text", text: "item" }],
                },
              ],
            },
          ],
        },
      ],
    };
    const doc = toDocument(editorJson);
    const paragraph = doc.content[0] as {
      content?: { marks?: { attrs?: Record<string, unknown> }[] }[];
    };
    expect(paragraph.content?.[0]?.marks?.[0]?.attrs).toEqual({
      href: "https://example.com",
    });
    const list = doc.content[1] as { attrs: Record<string, unknown> };
    expect(list.attrs).toEqual({ blockId: "b_strip00002", start: 2 });
    expect(list.attrs.type).toBeUndefined();
  });

  it("throws when block has no blockId", () => {
    expect(() =>
      toDocument({
        type: "doc",
        content: [
          {
            type: "paragraph",
            attrs: { blockId: null },
            content: [{ type: "text", text: "x" }],
          },
        ],
      }),
    ).toThrowError((error: unknown) => {
      expect(error).toBeInstanceOf(DocumentMappingError);
      expect((error as DocumentMappingError).code).toBe("VALIDATION");
    });
  });
});