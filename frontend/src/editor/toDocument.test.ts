// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, type JSONContent } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import { DocumentMappingError } from "./errors";
import { getTextEditorExtensions } from "./extensions";
import { fromDocument, toDocument } from "./mapping";

import hardbreakRaw from "../../../backend/src/test/resources/documents/hardbreak-emoji.json?raw";
import mergeParagraphRaw from "../../../backend/src/test/resources/documents/merge-paragraph.json?raw";
import documentExampleRaw from "../../../backend/src/test/resources/documents/document-example.json?raw";
import badBlockIdsNestedRaw from "../../../backend/src/test/resources/documents/bad-block-ids-nested.json?raw";

const hardbreak: unknown = JSON.parse(hardbreakRaw);
const mergeParagraph: unknown = JSON.parse(mergeParagraphRaw);
const documentExample: unknown = JSON.parse(documentExampleRaw);

function roundTrip(input: unknown): unknown {
  const editor = new Editor({
    extensions: getTextEditorExtensions(),
    content: fromDocument(input),
  });
  const out = toDocument(editor.getJSON());
  editor.destroy();
  return out;
}

function expectCode(
  fn: () => void,
  code: DocumentMappingError["code"],
  pointer?: string,
): void {
  try {
    fn();
    throw new Error("Expected DocumentMappingError");
  } catch (error) {
    expect(error).toBeInstanceOf(DocumentMappingError);
    const err = error as DocumentMappingError;
    expect(err.code).toBe(code);
    if (pointer !== undefined) {
      expect(err.details[0]?.pointer).toBe(pointer);
    }
  }
}

type JsonNode = Record<string, unknown>;

function doc(...blocks: JsonNode[]): JsonNode {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: blocks,
  };
}

function para(id: string, content?: unknown[]): JsonNode {
  const node: JsonNode = { type: "paragraph", attrs: { blockId: id } };
  if (content !== undefined) {
    node.content = content;
  }
  return node;
}

let tableBlockId = 0;

function nextTableBlockId(): string {
  tableBlockId += 1;
  return `b_${String(tableBlockId).padStart(10, "0")}`;
}

function tableParagraph(text = "cell"): JsonNode {
  return para(nextTableBlockId(), [{ type: "text", text }]);
}

function tableCell(
  cellType: "tableCell" | "tableHeader" = "tableCell",
  attrs: JsonNode = {},
  content: JsonNode[] = [tableParagraph()],
): JsonNode {
  return {
    type: cellType,
    attrs: { blockId: nextTableBlockId(), ...attrs },
    content,
  };
}

function tableRow(...cells: JsonNode[]): JsonNode {
  return {
    type: "tableRow",
    attrs: { blockId: nextTableBlockId() },
    content: cells,
  };
}

function table(...rows: JsonNode[]): JsonNode {
  return {
    type: "table",
    attrs: { blockId: nextTableBlockId() },
    content: rows,
  };
}

describe("toDocument", () => {
  it("round trips hardbreak-emoji.json", () => {
    expect(roundTrip(hardbreak)).toEqual(hardbreak);
  });

  it("keeps the block id of merge-paragraph.json and joins its adjacent text nodes", () => {
    // ProseMirror merges adjacent text nodes with the same marks; the text and the id are unchanged.
    expect(roundTrip(mergeParagraph)).toEqual({
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_upper00001" },
          content: [{ type: "text", text: "Merged paragraph" }],
        },
      ],
    });
  });

  it("round trips document-example.json unchanged", () => {
    expect(roundTrip(documentExample)).toEqual(documentExample);
  });

  it("merges adjacent text nodes with identical marks", () => {
    const marks = [{ type: "bold" }];
    const input = doc(
      para("b_merge00001", [
        { type: "text", text: "same ", marks },
        { type: "text", text: "marks", marks },
      ]),
    );

    expect(toDocument(input)).toEqual(
      doc(para("b_merge00001", [{ type: "text", text: "same marks", marks }])),
    );
  });

  it("keeps adjacent text nodes with different marks or link attrs separate", () => {
    const input = doc(
      para("b_merge00002", [
        { type: "text", text: "bold", marks: [{ type: "bold" }] },
        { type: "text", text: "italic", marks: [{ type: "italic" }] },
        {
          type: "text",
          text: "first",
          marks: [{ type: "link", attrs: { href: "https://example.com/first" } }],
        },
        {
          type: "text",
          text: "second",
          marks: [{ type: "link", attrs: { href: "https://example.com/second" } }],
        },
      ]),
    );

    expect(toDocument(input)).toEqual(input);
  });

  it("merges text nodes whose marks have different orders", () => {
    const marks = [
      { type: "bold" },
      { type: "link", attrs: { href: "https://example.com", title: "Example" } },
    ];
    const input = doc(
      para("b_merge00003", [
        { type: "text", text: "ordered ", marks },
        { type: "text", text: "marks", marks: [...marks].reverse() },
      ]),
    );

    expect(toDocument(input)).toEqual(
      doc(para("b_merge00003", [{ type: "text", text: "ordered marks", marks }])),
    );
  });

  it("does not merge text nodes across a hardBreak", () => {
    const marks = [{ type: "bold" }];
    const input = doc(
      para("b_merge00004", [
        { type: "text", text: "before", marks },
        { type: "hardBreak" },
        { type: "text", text: "after", marks },
      ]),
    );

    expect(toDocument(input)).toEqual(input);
  });

  it("round trips headers, valid merges, widths, and multiple cell paragraphs", () => {
    const input = doc(
      table(
        tableRow(
          tableCell("tableHeader"),
          tableCell("tableHeader", { colspan: 2 }),
        ),
        tableRow(
          tableCell("tableCell", { rowspan: 2 }),
          tableCell("tableCell", { colwidth: [120] }),
          tableCell("tableCell", {}, [tableParagraph("one"), tableParagraph("two")]),
        ),
        tableRow(tableCell("tableCell", { colspan: 2 })),
      ),
    );

    expect(roundTrip(input)).toEqual(input);
  });

  it("omits explicit default cell attributes and retains an empty colwidth array", () => {
    const defaultCell = tableCell("tableCell", {
      colspan: 1,
      rowspan: 1,
      colwidth: null,
    });
    const emptyWidthCell = tableCell("tableCell", { colwidth: [] });
    const output = roundTrip(doc(table(tableRow(defaultCell, emptyWidthCell)))) as JSONContent;
    const cells = output.content?.[0]?.content?.[0]?.content;

    expect(cells?.[0]?.attrs).toEqual({
      blockId: (defaultCell.attrs as JsonNode).blockId,
    });
    expect(cells?.[1]?.attrs).toEqual({
      blockId: (emptyWidthCell.attrs as JsonNode).blockId,
      colwidth: [],
    });
  });

  it.each(["tableCell", "tableHeader"] as const)(
    "omits default spans and retains colspan 2 on %s",
    (cellType) => {
      const defaultCell = tableCell(cellType, { colspan: 1, rowspan: 1 });
      const spanningCell = tableCell(cellType, { colspan: 2, rowspan: 1 });
      const output = roundTrip(doc(table(tableRow(defaultCell, spanningCell)))) as JSONContent;
      const cells = output.content?.[0]?.content?.[0]?.content;

      expect(cells?.[0]?.attrs).toEqual({
        blockId: (defaultCell.attrs as JsonNode).blockId,
      });
      expect(cells?.[1]?.attrs).toEqual({
        blockId: (spanningCell.attrs as JsonNode).blockId,
        colspan: 2,
      });
    },
  );

  it("round trips the valid table subtree from bad-block-ids-nested.json", () => {
    const fixture = JSON.parse(badBlockIdsNestedRaw) as { content: JsonNode[] };
    const fixtureTable = fixture.content.find((node) => node.type === "table");
    if (!fixtureTable) throw new Error("Expected a table in the fixture");

    const input = doc(fixtureTable);
    expect(roundTrip(input)).toEqual(input);
  });

  it("round trips a figure without a caption and a footnotes block", () => {
    const input = doc(
      {
        type: "figure",
        attrs: { blockId: "b_test000301" },
        content: [
          {
            type: "image",
            attrs: {
              mediaId: "6f1c0000-0000-4000-8000-000000000001",
              alt: "Uncaptioned image",
            },
          },
        ],
      },
      {
        type: "footnotes",
        attrs: { blockId: "b_test000302" },
        content: [para("b_test000303", [{ type: "text", text: "A note" }])],
      },
    );
    expect(roundTrip(input)).toEqual(input);
  });

  it("omits a null image alt", () => {
    const input = doc({
      type: "figure",
      attrs: { blockId: "b_test000304" },
      content: [
        {
          type: "image",
          attrs: {
            mediaId: "6f1c0000-0000-4000-8000-000000000001",
            alt: null,
          },
        },
      ],
    });
    const output = toDocument(input) as JSONContent;
    expect(output.content?.[0]?.content?.[0]?.attrs).toEqual({
      mediaId: "6f1c0000-0000-4000-8000-000000000001",
    });
  });

  it("round trips all supported text blocks and marks", () => {
    const input = doc(
      {
        type: "heading",
        attrs: { blockId: "b_test000001", level: 2 },
        content: [{ type: "text", text: "Heading" }],
      },
      {
        type: "orderedList",
        attrs: { blockId: "b_test000002", start: 3 },
        content: [
          {
            type: "listItem",
            attrs: { blockId: "b_test000003" },
            content: [
              para("b_test000004", [{ type: "text", text: "Third item" }]),
            ],
          },
        ],
      },
      {
        type: "orderedList",
        attrs: { blockId: "b_test000005", start: 0 },
        content: [
          {
            type: "listItem",
            attrs: { blockId: "b_test000006" },
            content: [
              para("b_test000007", [{ type: "text", text: "Zero item" }]),
            ],
          },
        ],
      },
      {
        type: "bulletList",
        attrs: { blockId: "b_test000008" },
        content: [
          {
            type: "listItem",
            attrs: { blockId: "b_test000009" },
            content: [
              para("b_test000010", [{ type: "text", text: "Outer item" }]),
              {
                type: "bulletList",
                attrs: { blockId: "b_test000011" },
                content: [
                  {
                    type: "listItem",
                    attrs: { blockId: "b_test000012" },
                    content: [
                      para("b_test000013", [
                        { type: "text", text: "Nested item" },
                      ]),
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
        attrs: { blockId: "b_test000014" },
        content: [
          para("b_test000015", [{ type: "text", text: "Quoted text" }]),
          {
            type: "orderedList",
            attrs: { blockId: "b_test000016" },
            content: [
              {
                type: "listItem",
                attrs: { blockId: "b_test000017" },
                content: [
                  para("b_test000018", [
                    { type: "text", text: "Quoted item" },
                  ]),
                ],
              },
            ],
          },
        ],
      },
      {
        type: "codeBlock",
        attrs: { blockId: "b_test000019", language: "ts" },
        content: [
          {
            type: "text",
            text: "const answer: number = 42;\nconsole.log(answer);",
          },
        ],
      },
      {
        type: "codeBlock",
        attrs: { blockId: "b_test000020" },
        content: [{ type: "text", text: "No language" }],
      },
      para("b_test000021", [
        {
          type: "text",
          text: "bold code",
          marks: [{ type: "bold" }, { type: "code" }],
        },
        { type: "text", text: " " },
        { type: "text", text: "italic", marks: [{ type: "italic" }] },
        { type: "text", text: " " },
        { type: "text", text: "strike", marks: [{ type: "strike" }] },
        { type: "text", text: " " },
        { type: "text", text: "subscript", marks: [{ type: "subscript" }] },
        { type: "text", text: " " },
        {
          type: "text",
          text: "superscript",
          marks: [{ type: "superscript" }],
        },
        { type: "text", text: " " },
        {
          type: "text",
          text: "example",
          marks: [
            {
              type: "link",
              attrs: { href: "https://example.org", title: "Example" },
            },
          ],
        },
        { type: "text", text: " " },
        {
          type: "text",
          text: "email",
          marks: [
            { type: "link", attrs: { href: "mailto:editor@example.org" } },
          ],
        },
      ]),
      {
        type: "horizontalRule",
        attrs: { blockId: "b_test000022" },
      },
      para("b_test000023"),
    );
    expect(roundTrip(input)).toEqual(input);
  });

  it("strips link target, rel and class and orderedList type", () => {
    const href = "https://example.org";
    const input = doc(
      para("b_test000101", [
        {
          type: "text",
          text: "link",
          marks: [
            {
              type: "link",
              attrs: {
                href,
                target: "_blank",
                rel: "noopener",
                class: null,
                title: null,
              },
            },
          ],
        },
      ]),
      {
        type: "orderedList",
        attrs: { blockId: "b_test000102", start: 1, type: null },
        content: [
          {
            type: "listItem",
            attrs: { blockId: "b_test000103" },
            content: [
              para("b_test000104", [{ type: "text", text: "item" }]),
            ],
          },
        ],
      },
    );
    const output = toDocument(input) as JSONContent;
    expect(output.content?.[0]?.content?.[0]?.marks?.[0]?.attrs).toEqual({ href });
    expect(output.content?.[1]?.attrs).toEqual({ blockId: "b_test000102" });
  });

  it("drops a javascript link but keeps its text", () => {
    const input = doc(
      para("b_test000201", [
        {
          type: "text",
          text: "click",
          marks: [
            { type: "link", attrs: { href: "javascript:alert(1)" } },
          ],
        },
      ]),
    );
    expect(toDocument(input)).toEqual(
      doc(para("b_test000201", [{ type: "text", text: "click" }])),
    );
  });

  it("throws VALIDATION with the blockId pointer for a null blockId", () => {
    expectCode(
      () =>
        toDocument(
          doc({
            type: "paragraph",
            attrs: { blockId: null },
            content: [{ type: "text", text: "text" }],
          }),
        ),
      "VALIDATION",
      "/content/0/attrs/blockId",
    );
  });
});
