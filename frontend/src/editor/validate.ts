// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  BLOCK_ID_PATTERN,
  CONTRACT_MARK_TYPES,
  CONTRACT_NODE_TYPES,
  LINK_HREF_PATTERN,
  SCHEMA_VERSION,
  UNSUPPORTED_NODE_TYPES,
} from "./contract";
import { DocumentMappingError, type DocumentMappingErrorCode } from "./errors";

const NODE_TYPES = new Set<string>(CONTRACT_NODE_TYPES);
const MARK_TYPES = new Set<string>(CONTRACT_MARK_TYPES);
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const BLOCK_ATTRS: Record<string, readonly string[]> = {
  paragraph: ["blockId"],
  heading: ["blockId", "level"],
  bulletList: ["blockId"],
  orderedList: ["blockId", "start"],
  listItem: ["blockId"],
  blockquote: ["blockId"],
  codeBlock: ["blockId", "language"],
  figure: ["blockId"],
  figcaption: ["blockId"],
  table: ["blockId"],
  tableRow: ["blockId"],
  tableCell: ["blockId", "colspan", "rowspan", "colwidth"],
  tableHeader: ["blockId", "colspan", "rowspan", "colwidth"],
  horizontalRule: ["blockId"],
  footnotes: ["blockId"],
};

function fail(code: DocumentMappingErrorCode, message: string, pointer: string): never {
  throw new DocumentMappingError(code, message, [{ message, pointer }]);
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function checkKeys(obj: Record<string, unknown>, allowed: readonly string[], ptr: string): void {
  const allowedSet = new Set(allowed);
  for (const key of Object.keys(obj)) {
    if (!allowedSet.has(key)) fail("VALIDATION", `Unknown key "${key}".`, `${ptr}/${key}`);
  }
}

function isInt(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value);
}

function validateMark(input: unknown, ptr: string): void {
  if (!isPlainObject(input)) fail("VALIDATION", "Mark must be an object.", ptr);
  if (typeof input.type !== "string") fail("VALIDATION", "Mark type must be a string.", `${ptr}/type`);
  if (!MARK_TYPES.has(input.type)) fail("UNKNOWN_NODE", `Unknown mark type "${input.type}".`, `${ptr}/type`);
  if (input.type === "link") {
    checkKeys(input, ["type", "attrs"], ptr);
    const attrs = input.attrs;
    if (!isPlainObject(attrs)) fail("VALIDATION", "Link mark attrs must be an object.", `${ptr}/attrs`);
    checkKeys(attrs, ["href", "title"], `${ptr}/attrs`);
    if (typeof attrs.href !== "string" || !LINK_HREF_PATTERN.test(attrs.href)) {
      fail("VALIDATION", "Link href must start with https:, http:, or mailto:.", `${ptr}/attrs/href`);
    }
    if (attrs.title !== undefined && attrs.title !== null && typeof attrs.title !== "string") {
      fail("VALIDATION", "Link title must be a string or null.", `${ptr}/attrs/title`);
    }
    return;
  }
  checkKeys(input, ["type"], ptr);
}

function validateBlockAttrs(attrs: unknown, keys: readonly string[], ptr: string, type: string): void {
  if (!isPlainObject(attrs)) fail("VALIDATION", "Node attrs must be an object.", ptr);
  checkKeys(attrs, keys, ptr);
  if (typeof attrs.blockId !== "string" || !BLOCK_ID_PATTERN.test(attrs.blockId)) {
    fail("VALIDATION", "blockId must match b_<10 lowercase alphanumerics>.", `${ptr}/blockId`);
  }
  if (type === "heading" && (!isInt(attrs.level) || attrs.level < 1 || attrs.level > 4)) {
    fail("VALIDATION", "Heading level must be an integer between 1 and 4.", `${ptr}/level`);
  }
  if (type === "orderedList" && attrs.start !== undefined && (!isInt(attrs.start) || attrs.start < 0)) {
    fail("VALIDATION", "Ordered list start must be an integer >= 0.", `${ptr}/start`);
  }
  if (type === "codeBlock" && attrs.language !== undefined && attrs.language !== null && typeof attrs.language !== "string") {
    fail("VALIDATION", "Code block language must be a string or null.", `${ptr}/language`);
  }
  if (type === "tableCell" || type === "tableHeader") {
    for (const key of ["colspan", "rowspan"] as const) {
      if (attrs[key] !== undefined && (!isInt(attrs[key]) || attrs[key] < 1)) {
        fail("VALIDATION", `Table cell ${key} must be an integer >= 1.`, `${ptr}/${key}`);
      }
    }
    if (attrs.colwidth !== undefined && attrs.colwidth !== null && !Array.isArray(attrs.colwidth)) {
      fail("VALIDATION", "Table cell colwidth must be an array or null.", `${ptr}/colwidth`);
    }
  }
}

function validateNode(input: unknown, ptr: string): void {
  if (!isPlainObject(input)) fail("VALIDATION", "Node must be an object.", ptr);
  const type = input.type;
  if (typeof type !== "string") fail("VALIDATION", "Node type must be a string.", `${ptr}/type`);
  if (!NODE_TYPES.has(type)) fail("UNKNOWN_NODE", `Unknown node type "${type}".`, `${ptr}/type`);
  if (UNSUPPORTED_NODE_TYPES.has(type)) fail("UNSUPPORTED_NODE", `Node type "${type}" is not supported by the editor.`, `${ptr}/type`);
  if (type === "doc") fail("VALIDATION", "Nested doc node is not allowed.", ptr);
  if (type === "text") {
    checkKeys(input, ["type", "text", "marks"], ptr);
    if (typeof input.text !== "string" || input.text.length === 0) {
      fail("VALIDATION", "Text node text must be a non-empty string.", `${ptr}/text`);
    }
    if (input.marks !== undefined) {
      if (!Array.isArray(input.marks)) fail("VALIDATION", "Text marks must be an array.", `${ptr}/marks`);
      input.marks.forEach((mark, i) => validateMark(mark, `${ptr}/marks/${i}`));
    }
    return;
  }
  if (type === "hardBreak") {
    checkKeys(input, ["type"], ptr);
    return;
  }
  if (type === "image") {
    checkKeys(input, ["type", "attrs"], ptr);
    const attrs = input.attrs;
    if (!isPlainObject(attrs)) fail("VALIDATION", "Image attrs must be an object.", `${ptr}/attrs`);
    checkKeys(attrs, ["mediaId", "alt"], `${ptr}/attrs`);
    if (typeof attrs.mediaId !== "string" || !UUID_PATTERN.test(attrs.mediaId)) {
      fail("VALIDATION", "Image mediaId must be a UUID.", `${ptr}/attrs/mediaId`);
    }
    if (attrs.alt !== undefined && attrs.alt !== null && typeof attrs.alt !== "string") {
      fail("VALIDATION", "Image alt must be a string or null.", `${ptr}/attrs/alt`);
    }
    return;
  }
  const attrKeys = BLOCK_ATTRS[type];
  if (attrKeys) {
    checkKeys(input, type === "horizontalRule" ? ["type", "attrs"] : ["type", "attrs", "content"], ptr);
    validateBlockAttrs(input.attrs, attrKeys, `${ptr}/attrs`, type);
    if (type !== "horizontalRule" && input.content !== undefined) {
      if (!Array.isArray(input.content)) fail("VALIDATION", "Node content must be an array.", `${ptr}/content`);
      input.content.forEach((child, i) => validateNode(child, `${ptr}/content/${i}`));
    }
  }
}

/**
 * Validates document JSON against the editor contract before schema parsing.
 * Throws {@link DocumentMappingError} with a JSON Pointer to the first problem.
 */
export function validateDocumentJson(input: unknown): void {
  if (!isPlainObject(input)) fail("VALIDATION", "Document must be an object.", "");
  if (input.type !== "doc") fail("VALIDATION", 'Root node type must be "doc".', "/type");
  const attrs = input.attrs;
  if (!isPlainObject(attrs)) fail("VALIDATION", "doc.attrs must be an object.", "/attrs");
  // Check the version first: a newer document may legitimately have other keys.
  if (attrs.schemaVersion !== SCHEMA_VERSION) {
    fail("SCHEMA_VERSION", `Document schemaVersion must be ${SCHEMA_VERSION}.`, "/attrs/schemaVersion");
  }
  checkKeys(input, ["type", "attrs", "content"], "");
  checkKeys(attrs, ["schemaVersion"], "/attrs");
  const content = input.content;
  if (!Array.isArray(content) || content.length === 0) {
    fail("VALIDATION", "doc.content must be a non-empty array.", "/content");
  }
  content.forEach((child, i) => validateNode(child, `/content/${i}`));
}
