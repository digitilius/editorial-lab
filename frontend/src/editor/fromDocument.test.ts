// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { DocumentMappingError } from "./errors";
import { fromDocument, toDocument } from "./mapping";

import hardbreakRaw from "../../../backend/src/test/resources/documents/hardbreak-emoji.json?raw";
import mergeParagraphRaw from "../../../backend/src/test/resources/documents/merge-paragraph.json?raw";
import documentExampleRaw from "../../../backend/src/test/resources/documents/document-example.json?raw";
import unknownNodeRaw from "../../../backend/src/test/resources/documents/unknown-node.json?raw";
import unknownMarkRaw from "../../../backend/src/test/resources/documents/unknown-mark.json?raw";
import schemaVersion2Raw from "../../../backend/src/test/resources/documents/schema-version-2.json?raw";
import headingLevel7Raw from "../../../backend/src/test/resources/documents/heading-level-7.json?raw";

const hardbreak: unknown = JSON.parse(hardbreakRaw);
const mergeParagraph: unknown = JSON.parse(mergeParagraphRaw);
const documentExample: unknown = JSON.parse(documentExampleRaw);
const unknownNode: unknown = JSON.parse(unknownNodeRaw);
const unknownMark: unknown = JSON.parse(unknownMarkRaw);
const schemaVersion2: unknown = JSON.parse(schemaVersion2Raw);
const headingLevel7: unknown = JSON.parse(headingLevel7Raw);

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

describe("fromDocument", () => {
  it("accepts hardbreak-emoji.json", () => {
    const result = fromDocument(hardbreak);
    expect(result.type).toBe("doc");
  });

  it("accepts merge-paragraph.json", () => {
    const result = fromDocument(mergeParagraph);
    expect(result.type).toBe("doc");
  });

  it("accepts document-example.json as is", () => {
    const result = fromDocument(documentExample);
    expect(result.type).toBe("doc");
  });

  it("rejects unknown-node.json", () => {
    expectCode(() => fromDocument(unknownNode), "UNKNOWN_NODE");
  });

  it("rejects unknown-mark.json", () => {
    expectCode(() => fromDocument(unknownMark), "UNKNOWN_NODE");
  });

  it("rejects schema-version-2.json", () => {
    expectCode(
      () => fromDocument(schemaVersion2),
      "SCHEMA_VERSION",
      "/attrs/schemaVersion",
    );
  });

  it("rejects heading-level-7.json", () => {
    expectCode(() => fromDocument(headingLevel7), "VALIDATION");
  });

  it("accepts headers, valid merged cells, and multiple paragraphs", () => {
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

    expect(fromDocument(input).type).toBe("doc");
  });

  it("rejects empty tables, rows, and cells", () => {
    const invalidTables = [
      table(),
      table(tableRow()),
      table(tableRow(tableCell("tableCell", {}, []))),
    ];

    for (const invalidTable of invalidTables) {
      expectCode(() => fromDocument(doc(invalidTable)), "VALIDATION");
    }
  });

  it("rejects headings, lists, and nested tables inside cells", () => {
    const invalidChildren = [
      {
        type: "heading",
        attrs: { blockId: nextTableBlockId(), level: 2 },
        content: [{ type: "text", text: "bad" }],
      },
      {
        type: "bulletList",
        attrs: { blockId: nextTableBlockId() },
        content: [
          {
            type: "listItem",
            attrs: { blockId: nextTableBlockId() },
            content: [tableParagraph("bad")],
          },
        ],
      },
      table(tableRow(tableCell())),
    ];

    for (const child of invalidChildren) {
      const input = doc(table(tableRow(tableCell("tableCell", {}, [child]))));
      expectCode(() => fromDocument(input), "VALIDATION");
    }
  });

  it.each(["tableCell", "tableHeader"] as const)("rejects align on %s", (cellType) => {
    const input = doc(table(tableRow(tableCell(cellType, { align: "left" }))));
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/content/0/content/0/attrs/align",
    );
  });

  it.each([
    ["colspan", 0],
    ["rowspan", 0],
    ["colspan", 1.5],
    ["rowspan", "2"],
    ["colspan", null],
  ])("rejects invalid %s value %s", (key, value) => {
    const input = doc(table(tableRow(tableCell("tableCell", { [key]: value }))));
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      `/content/0/content/0/content/0/attrs/${key}`,
    );
  });

  it.each([120, "120", {}])("rejects non-array colwidth value %s", (colwidth) => {
    const input = doc(table(tableRow(tableCell("tableCell", { colwidth }))));
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/content/0/content/0/attrs/colwidth",
    );
  });

  it("rejects an image with a non-UUID mediaId", () => {
    const input = doc({
      type: "figure",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [{ type: "image", attrs: { mediaId: "not-a-uuid" } }],
    });
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/content/0/attrs/mediaId",
    );
  });

  it("rejects an image with a blockId attribute", () => {
    const input = doc({
      type: "figure",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [
        {
          type: "image",
          attrs: {
            mediaId: "6f1c0000-0000-4000-8000-000000000001",
            blockId: "b_aaaaaaaa02",
          },
        },
      ],
    });
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/content/0/attrs/blockId",
    );
  });

  it("rejects a figure whose first child is a figcaption", () => {
    const input = doc({
      type: "figure",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [
        { type: "figcaption", attrs: { blockId: "b_aaaaaaaa02" } },
        {
          type: "image",
          attrs: { mediaId: "6f1c0000-0000-4000-8000-000000000001" },
        },
      ],
    });
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects link href javascript:alert(1)", () => {
    const input = doc(
      para("b_aaaaaaaa01", [
        {
          type: "text",
          text: "click",
          marks: [{ type: "link", attrs: { href: "javascript:alert(1)" } }],
        },
      ]),
    );
    try {
      fromDocument(input);
      throw new Error("Expected DocumentMappingError");
    } catch (error) {
      expect(error).toBeInstanceOf(DocumentMappingError);
      const err = error as DocumentMappingError;
      expect(err.code).toBe("VALIDATION");
      expect(err.details[0]?.pointer.endsWith("/attrs/href")).toBe(true);
    }
  });

  it("rejects listItem whose first child is a bulletList", () => {
    const input = doc({
      type: "bulletList",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [
        {
          type: "listItem",
          attrs: { blockId: "b_aaaaaaaa02" },
          content: [
            {
              type: "bulletList",
              attrs: { blockId: "b_aaaaaaaa03" },
              content: [
                {
                  type: "listItem",
                  attrs: { blockId: "b_aaaaaaaa04" },
                  content: [para("b_aaaaaaaa05", [{ type: "text", text: "x" }])],
                },
              ],
            },
          ],
        },
      ],
    });
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects heading inside listItem", () => {
    const input = doc({
      type: "bulletList",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [
        {
          type: "listItem",
          attrs: { blockId: "b_aaaaaaaa02" },
          content: [
            {
              type: "heading",
              attrs: { blockId: "b_aaaaaaaa03", level: 2 },
              content: [{ type: "text", text: "bad" }],
            },
          ],
        },
      ],
    });
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects extra attribute on a paragraph", () => {
    const input = doc({
      type: "paragraph",
      attrs: { blockId: "b_aaaaaaaa01", align: "left" },
      content: [{ type: "text", text: "hi" }],
    });
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/attrs/align",
    );
  });

  it("rejects paragraph without blockId", () => {
    const input = doc({
      type: "paragraph",
      attrs: {},
      content: [{ type: "text", text: "hi" }],
    });
    expectCode(
      () => fromDocument(input),
      "VALIDATION",
      "/content/0/attrs/blockId",
    );
  });

  it("rejects codeBlock with bold text", () => {
    const input = doc({
      type: "codeBlock",
      attrs: { blockId: "b_aaaaaaaa01", language: null },
      content: [
        {
          type: "text",
          text: "const x = 1;",
          marks: [{ type: "bold" }],
        },
      ],
    });
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects empty text", () => {
    const input = doc(para("b_aaaaaaaa01", [{ type: "text", text: "" }]));
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects empty text in a codeBlock", () => {
    const input = doc({
      type: "codeBlock",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [{ type: "text", text: "" }],
    });
    expectCode(() => fromDocument(input), "VALIDATION", "/content/0/content/0/text");
  });

  it("accepts an empty codeBlock and round-trips it", () => {
    const input = doc({
      type: "codeBlock",
      attrs: { blockId: "b_aaaaaaaa01" },
    });

    expect(toDocument(fromDocument(input))).toEqual(input);
  });

  it("rejects empty doc content", () => {
    const input = { type: "doc", attrs: { schemaVersion: 1 }, content: [] };
    expectCode(() => fromDocument(input), "VALIDATION");
  });

  it("rejects a non-object input (null)", () => {
    expectCode(() => fromDocument(null), "VALIDATION");
  });

  it("accepts orderedList with start 0 and a link with title null", () => {
    const input = doc({
      type: "orderedList",
      attrs: { blockId: "b_aaaaaaaa01", start: 0 },
      content: [
        {
          type: "listItem",
          attrs: { blockId: "b_aaaaaaaa02" },
          content: [
            para("b_aaaaaaaa03", [
              {
                type: "text",
                text: "link",
                marks: [
                  {
                    type: "link",
                    attrs: { href: "https://example.com", title: null },
                  },
                ],
              },
            ]),
          ],
        },
      ],
    });
    const result = fromDocument(input);
    expect(result.type).toBe("doc");
  });
});
