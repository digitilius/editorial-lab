// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { DocumentMappingError } from "./errors";
import { fromDocument } from "./mapping";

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

  it("rejects a table as unsupported", () => {
    const input = doc({
      type: "table",
      attrs: { blockId: "b_aaaaaaaa01" },
      content: [],
    });
    expectCode(() => fromDocument(input), "UNSUPPORTED_NODE", "/content/0/type");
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
