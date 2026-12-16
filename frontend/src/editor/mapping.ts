// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { getSchema, type JSONContent } from "@tiptap/core";

import type { components } from "../api/schema";
import { BLOCK_ID_PATTERN, LINK_HREF_PATTERN, SCHEMA_VERSION } from "./contract";
import { DocumentMappingError } from "./errors";
import { getTextEditorExtensions } from "./extensions";
import { validateDocumentJson } from "./validate";

export type DocumentJson = components["schemas"]["document.schema"];

const schema = getSchema(getTextEditorExtensions());

/**
 * Turns the backend document JSON into editor JSON. Refuses unknown or not yet supported nodes
 * and marks, other schema versions and anything the editor schema would change or drop.
 */
export function fromDocument(input: unknown): JSONContent {
  validateDocumentJson(input);
  try {
    const node = schema.nodeFromJSON(input);
    // check() rejects content the schema does not allow (e.g. a heading in a list item).
    node.check();
    return node.toJSON() as JSONContent;
  } catch (error) {
    if (error instanceof RangeError) {
      throw new DocumentMappingError("VALIDATION", error.message, [{ message: error.message, pointer: "" }]);
    }
    throw error;
  }
}

type JsonAttrs = Record<string, unknown>;
type JsonMarks = NonNullable<JSONContent["marks"]>;

function serializeTableCellAttrs(attrs: JsonAttrs): JsonAttrs {
  return {
    ...(typeof attrs.colspan === "number" && Number.isInteger(attrs.colspan) && attrs.colspan > 1
      ? { colspan: attrs.colspan }
      : {}),
    ...(typeof attrs.rowspan === "number" && Number.isInteger(attrs.rowspan) && attrs.rowspan > 1
      ? { rowspan: attrs.rowspan }
      : {}),
    ...(Array.isArray(attrs.colwidth) ? { colwidth: attrs.colwidth } : {}),
  };
}

const EXTRA_BLOCK_ATTRS: Record<string, (attrs: JsonAttrs) => JsonAttrs> = {
  paragraph: () => ({}),
  bulletList: () => ({}),
  listItem: () => ({}),
  blockquote: () => ({}),
  figure: () => ({}),
  figcaption: () => ({}),
  table: () => ({}),
  tableRow: () => ({}),
  tableCell: serializeTableCellAttrs,
  tableHeader: serializeTableCellAttrs,
  horizontalRule: () => ({}),
  footnotes: () => ({}),
  heading: (attrs) => ({ level: attrs.level }),
  orderedList: (attrs) =>
    typeof attrs.start === "number" && Number.isInteger(attrs.start) && attrs.start !== 1
      ? { start: attrs.start }
      : {},
  codeBlock: (attrs) =>
    typeof attrs.language === "string" && attrs.language.length > 0
      ? { language: attrs.language }
      : {},
};

const SIMPLE_MARK_TYPES = new Set(["bold", "italic", "code", "strike", "subscript", "superscript"]);

function serializeMarks(marks: JsonMarks, pointer: string): JsonMarks {
  const result: JsonMarks = [];
  marks.forEach((mark, index) => {
    const markPointer = `${pointer}/marks/${index}`;
    if (SIMPLE_MARK_TYPES.has(mark.type)) {
      result.push({ type: mark.type });
      return;
    }
    if (mark.type !== "link") {
      const message = `Unknown mark type "${mark.type}".`;
      throw new DocumentMappingError("UNKNOWN_NODE", message, [{ message, pointer: `${markPointer}/type` }]);
    }
    const href = mark.attrs?.href;
    if (typeof href !== "string" || !LINK_HREF_PATTERN.test(href)) return;
    const title = mark.attrs?.title;
    result.push({
      type: "link",
      attrs: {
        href,
        ...(typeof title === "string" && title.length > 0 ? { title } : {}),
      },
    });
  });
  return result;
}

function canonicalMarks(marks: JsonMarks | undefined): string {
  return JSON.stringify((marks ?? []).map((mark) => JSON.stringify(mark)).sort());
}

function mergeAdjacentTextNodes(content: JSONContent[]): JSONContent[] {
  const merged: JSONContent[] = [];
  for (const node of content) {
    const previous = merged[merged.length - 1];
    if (
      previous?.type === "text" &&
      node.type === "text" &&
      canonicalMarks(previous.marks) === canonicalMarks(node.marks)
    ) {
      previous.text = `${previous.text ?? ""}${node.text ?? ""}`;
    } else {
      merged.push(node);
    }
  }
  return merged;
}

function serializeNode(node: JSONContent, pointer: string): JSONContent {
  const type = node.type ?? "";
  if (type === "text") {
    const result: JSONContent = { type, text: node.text };
    const marks = node.marks ? serializeMarks(node.marks, pointer) : [];
    if (marks.length > 0) result.marks = marks;
    return result;
  }
  if (type === "hardBreak") return { type };
  if (type === "image") {
    const mediaId = node.attrs?.mediaId;
    if (typeof mediaId !== "string" || mediaId.length === 0) {
      const message = "Image mediaId must be a non-empty string.";
      const mediaIdPointer = `${pointer}/attrs/mediaId`;
      throw new DocumentMappingError("VALIDATION", message, [{ message, pointer: mediaIdPointer }]);
    }
    const alt = node.attrs?.alt;
    return {
      type,
      attrs: { mediaId, ...(typeof alt === "string" ? { alt } : {}) },
    };
  }

  let result: JSONContent;
  if (type === "doc") {
    result = { type, attrs: { schemaVersion: SCHEMA_VERSION } };
  } else {
    const serializeAttrs = EXTRA_BLOCK_ATTRS[type];
    if (!serializeAttrs) {
      const message = `Unknown node type "${type}".`;
      throw new DocumentMappingError("UNKNOWN_NODE", message, [{ message, pointer: `${pointer}/type` }]);
    }
    const blockId = node.attrs?.blockId;
    if (typeof blockId !== "string" || !BLOCK_ID_PATTERN.test(blockId)) {
      const message = "blockId must match b_<10 lowercase alphanumerics>.";
      const blockIdPointer = `${pointer}/attrs/blockId`;
      throw new DocumentMappingError("VALIDATION", message, [{ message, pointer: blockIdPointer }]);
    }
    result = {
      type,
      attrs: { blockId, ...serializeAttrs(node.attrs ?? {}) },
    };
  }

  const content = node.content?.map((child, index) => serializeNode(child, `${pointer}/content/${index}`));
  if (content && content.length > 0) result.content = mergeAdjacentTextNodes(content);
  return result;
}

/** Serializes TipTap editor JSON to the document contract, retaining only contract attributes. */
export function toDocument(editorJson: JSONContent): DocumentJson {
  if (editorJson.type !== "doc") {
    const message = 'Root node type must be "doc".';
    throw new DocumentMappingError("VALIDATION", message, [{ message, pointer: "/type" }]);
  }
  return serializeNode(editorJson, "") as DocumentJson;
}
