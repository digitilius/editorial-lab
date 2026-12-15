// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  BLOCK_ID_PATTERN,
  CONTRACT_MARK_TYPES,
  CONTRACT_NODE_TYPES,
  IMPLEMENTED_NODE_TYPES,
  LINK_HREF_PATTERN,
  SCHEMA_VERSION,
  UNSUPPORTED_NODE_TYPES,
} from "./contract.ts";
import { DocumentMappingError } from "./errors.ts";

const CONTRACT_NODE_TYPE_SET = new Set<string>(CONTRACT_NODE_TYPES);
const CONTRACT_MARK_TYPE_SET = new Set<string>(CONTRACT_MARK_TYPES);

const DOC_ATTR_KEYS = new Set(["schemaVersion"]);
const BLOCK_ID_ONLY_ATTR_KEYS = new Set(["blockId"]);
const HEADING_ATTR_KEYS = new Set(["blockId", "level"]);
const ORDERED_LIST_ATTR_KEYS = new Set(["blockId", "start"]);
const CODE_BLOCK_ATTR_KEYS = new Set(["blockId", "language"]);
const LINK_MARK_ATTR_KEYS = new Set(["href", "title"]);

type JsonObject = Record<string, unknown>;

function throwError(
  code: DocumentMappingError["code"],
  message: string,
  pointer: string,
): never {
  throw new DocumentMappingError(code, message, [{ message, pointer }]);
}

function assertObject(value: unknown, pointer: string): JsonObject {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    throwError("VALIDATION", `Expected object at ${pointer}`, pointer);
  }
  return value as JsonObject;
}

function assertOnlyKeys(
  obj: JsonObject,
  allowed: Set<string>,
  pointer: string,
): void {
  for (const key of Object.keys(obj)) {
    if (!allowed.has(key)) {
      throwError(
        "VALIDATION",
        `Unknown property "${key}" at ${pointer}`,
        `${pointer}/${key}`,
      );
    }
  }
}

function assertBlockId(attrs: JsonObject, pointer: string): void {
  const blockId = attrs.blockId;
  if (typeof blockId !== "string" || !BLOCK_ID_PATTERN.test(blockId)) {
    throwError(
      "VALIDATION",
      `Invalid or missing blockId at ${pointer}/blockId`,
      `${pointer}/blockId`,
    );
  }
}

function validateMarks(marks: unknown, pointer: string): void {
  if (marks === undefined || marks === null) {
    return;
  }
  if (!Array.isArray(marks)) {
    throwError("VALIDATION", `Marks must be an array at ${pointer}`, pointer);
  }
  for (let i = 0; i < marks.length; i++) {
    validateMark(marks[i], `${pointer}/${i}`);
  }
}

function validateMark(mark: unknown, pointer: string): void {
  const obj = assertObject(mark, pointer);
  assertOnlyKeys(obj, new Set(["type", "attrs"]), pointer);
  const type = obj.type;
  if (typeof type !== "string") {
    throwError("VALIDATION", `Mark type must be a string at ${pointer}/type`, `${pointer}/type`);
  }
  if (!CONTRACT_MARK_TYPE_SET.has(type)) {
    throwError(
      "UNKNOWN_NODE",
      `Unknown node or mark type "${type}" at ${pointer}/type`,
      `${pointer}/type`,
    );
  }
  if (type === "link") {
    const attrsPointer = `${pointer}/attrs`;
    const attrs = assertObject(obj.attrs, attrsPointer);
    assertOnlyKeys(attrs, LINK_MARK_ATTR_KEYS, attrsPointer);
    const href = attrs.href;
    if (typeof href !== "string" || !LINK_HREF_PATTERN.test(href)) {
      throwError(
        "VALIDATION",
        `Link mark requires valid href at ${attrsPointer}/href`,
        `${attrsPointer}/href`,
      );
    }
    if (
      attrs.title !== undefined &&
      attrs.title !== null &&
      typeof attrs.title !== "string"
    ) {
      throwError(
        "VALIDATION",
        `Link title must be a string or null at ${attrsPointer}/title`,
        `${attrsPointer}/title`,
      );
    }
    return;
  }
  if (obj.attrs !== undefined) {
    throwError(
      "VALIDATION",
      `Mark "${type}" must not have attrs at ${pointer}/attrs`,
      `${pointer}/attrs`,
    );
  }
}

function validateInlineNode(node: unknown, pointer: string): void {
  const obj = assertObject(node, pointer);
  assertOnlyKeys(obj, new Set(["type", "text", "marks"]), pointer);
  const type = obj.type;
  if (type === "text") {
    if (typeof obj.text !== "string" || obj.text.length === 0) {
      throwError(
        "VALIDATION",
        `Text node must have non-empty text at ${pointer}/text`,
        `${pointer}/text`,
      );
    }
    validateMarks(obj.marks, `${pointer}/marks`);
    return;
  }
  if (type === "hardBreak") {
    if (obj.text !== undefined || obj.marks !== undefined) {
      throwError("VALIDATION", `hardBreak must not carry text or marks`, pointer);
    }
    return;
  }
  resolveNodeType(type, `${pointer}/type`);
  throwError(
    "VALIDATION",
    `Inline node must be text or hardBreak at ${pointer}/type`,
    `${pointer}/type`,
  );
}

function resolveNodeType(type: unknown, pointer: string): string {
  if (typeof type !== "string") {
    throwError("VALIDATION", `Node type must be a string at ${pointer}`, pointer);
  }
  if (!CONTRACT_NODE_TYPE_SET.has(type)) {
    throwError(
      "UNKNOWN_NODE",
      `Unknown node or mark type "${type}" at ${pointer}`,
      pointer,
    );
  }
  if (UNSUPPORTED_NODE_TYPES.has(type)) {
    throwError(
      "UNSUPPORTED_NODE",
      `Unsupported node type "${type}" at ${pointer}`,
      pointer,
    );
  }
  if (!IMPLEMENTED_NODE_TYPES.has(type)) {
    throwError(
      "UNSUPPORTED_NODE",
      `Unsupported node type "${type}" at ${pointer}`,
      pointer,
    );
  }
  return type;
}

function validateListItemChildren(content: unknown[], pointer: string): void {
  if (content.length < 1) {
    throwError(
      "VALIDATION",
      `listItem must have at least one child at ${pointer}`,
      pointer,
    );
  }
  const first = content[0];
  const firstObj = assertObject(first, `${pointer}/0`);
  if (firstObj.type !== "paragraph") {
    throwError(
      "VALIDATION",
      `First listItem child must be a paragraph at ${pointer}/0/type`,
      `${pointer}/0/type`,
    );
  }
  validateNode(first, `${pointer}/0`);
  for (let i = 1; i < content.length; i++) {
    const child = assertObject(content[i], `${pointer}/${i}`);
    const childType = child.type;
    if (
      childType !== "paragraph" &&
      childType !== "bulletList" &&
      childType !== "orderedList"
    ) {
      throwError(
        "VALIDATION",
        `Invalid listItem child type "${String(childType)}" at ${pointer}/${i}/type`,
        `${pointer}/${i}/type`,
      );
    }
    validateNode(content[i], `${pointer}/${i}`);
  }
}

function validateBlockquoteChildren(content: unknown[], pointer: string): void {
  if (content.length < 1) {
    throwError(
      "VALIDATION",
      `blockquote must have at least one child at ${pointer}`,
      pointer,
    );
  }
  for (let i = 0; i < content.length; i++) {
    const child = assertObject(content[i], `${pointer}/${i}`);
    const childType = child.type;
    if (
      childType !== "paragraph" &&
      childType !== "bulletList" &&
      childType !== "orderedList"
    ) {
      throwError(
        "VALIDATION",
        `Invalid blockquote child at ${pointer}/${i}/type`,
        `${pointer}/${i}/type`,
      );
    }
    validateNode(content[i], `${pointer}/${i}`);
  }
}

function validateCodeBlockContent(content: unknown[] | undefined, pointer: string): void {
  if (content === undefined) {
    return;
  }
  if (!Array.isArray(content)) {
    throwError("VALIDATION", `codeBlock content must be an array`, `${pointer}/content`);
  }
  for (let i = 0; i < content.length; i++) {
    const childPtr = `${pointer}/content/${i}`;
    const child = assertObject(content[i], childPtr);
    assertOnlyKeys(child, new Set(["type", "text"]), childPtr);
    if (child.type !== "text") {
      throwError("VALIDATION", `codeBlock may only contain text nodes`, `${childPtr}/type`);
    }
    if (typeof child.text !== "string") {
      throwError("VALIDATION", `codeBlock text node requires text`, `${childPtr}/text`);
    }
    if (child.marks !== undefined) {
      throwError(
        "VALIDATION",
        `codeBlock text must not have marks`,
        `${childPtr}/marks`,
      );
    }
  }
}

function validateNode(node: unknown, pointer: string): void {
  const obj = assertObject(node, pointer);
  const allowedKeys = new Set(["type", "attrs", "content"]);
  assertOnlyKeys(obj, allowedKeys, pointer);

  const type = resolveNodeType(obj.type, `${pointer}/type`);
  const attrsPointer = `${pointer}/attrs`;

  if (type === "doc") {
    return;
  }

  if (type === "text" || type === "hardBreak") {
    validateInlineNode(obj, pointer);
    return;
  }

  const attrs = assertObject(obj.attrs ?? null, attrsPointer);
  if (obj.attrs === undefined || obj.attrs === null) {
    throwError("VALIDATION", `Missing attrs at ${attrsPointer}`, attrsPointer);
  }

  switch (type) {
    case "paragraph": {
      assertOnlyKeys(attrs, BLOCK_ID_ONLY_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (obj.content !== undefined) {
        if (!Array.isArray(obj.content)) {
          throwError("VALIDATION", `content must be an array`, `${pointer}/content`);
        }
        for (let i = 0; i < obj.content.length; i++) {
          validateInlineNode(obj.content[i], `${pointer}/content/${i}`);
        }
      }
      break;
    }
    case "heading": {
      assertOnlyKeys(attrs, HEADING_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      const level = attrs.level;
      if (
        typeof level !== "number" ||
        !Number.isInteger(level) ||
        level < 1 ||
        level > 4
      ) {
        throwError(
          "VALIDATION",
          `heading level must be an integer from 1 to 4`,
          `${attrsPointer}/level`,
        );
      }
      if (obj.content !== undefined) {
        if (!Array.isArray(obj.content)) {
          throwError("VALIDATION", `content must be an array`, `${pointer}/content`);
        }
        for (let i = 0; i < obj.content.length; i++) {
          validateInlineNode(obj.content[i], `${pointer}/content/${i}`);
        }
      }
      break;
    }
    case "bulletList":
    case "orderedList": {
      const allowed =
        type === "orderedList" ? ORDERED_LIST_ATTR_KEYS : BLOCK_ID_ONLY_ATTR_KEYS;
      assertOnlyKeys(attrs, allowed, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (type === "orderedList" && attrs.start !== undefined) {
        const start = attrs.start;
        if (typeof start !== "number" || !Number.isInteger(start) || start < 0) {
          throwError(
            "VALIDATION",
            `orderedList start must be an integer >= 0`,
            `${attrsPointer}/start`,
          );
        }
      }
      if (!Array.isArray(obj.content) || obj.content.length < 1) {
        throwError(
          "VALIDATION",
          `${type} must have at least one listItem`,
          `${pointer}/content`,
        );
      }
      for (let i = 0; i < obj.content.length; i++) {
        validateNode(obj.content[i], `${pointer}/content/${i}`);
      }
      break;
    }
    case "listItem": {
      assertOnlyKeys(attrs, BLOCK_ID_ONLY_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (!Array.isArray(obj.content)) {
        throwError("VALIDATION", `listItem must have content`, `${pointer}/content`);
      }
      validateListItemChildren(obj.content, `${pointer}/content`);
      break;
    }
    case "blockquote": {
      assertOnlyKeys(attrs, BLOCK_ID_ONLY_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (!Array.isArray(obj.content)) {
        throwError("VALIDATION", `blockquote must have content`, `${pointer}/content`);
      }
      validateBlockquoteChildren(obj.content, `${pointer}/content`);
      break;
    }
    case "codeBlock": {
      assertOnlyKeys(attrs, CODE_BLOCK_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (
        attrs.language !== undefined &&
        attrs.language !== null &&
        typeof attrs.language !== "string"
      ) {
        throwError(
          "VALIDATION",
          `codeBlock language must be a string or null`,
          `${attrsPointer}/language`,
        );
      }
      validateCodeBlockContent(
        obj.content as unknown[] | undefined,
        pointer,
      );
      break;
    }
    case "horizontalRule": {
      assertOnlyKeys(attrs, BLOCK_ID_ONLY_ATTR_KEYS, attrsPointer);
      assertBlockId(attrs, attrsPointer);
      if (obj.content !== undefined) {
        throwError(
          "VALIDATION",
          `horizontalRule must not have content`,
          `${pointer}/content`,
        );
      }
      break;
    }
    default:
      break;
  }
}

export function validateDocumentStructure(input: unknown): void {
  const root = assertObject(input, "");
  assertOnlyKeys(root, new Set(["type", "attrs", "content"]), "");
  if (root.type !== "doc") {
    throwError("VALIDATION", `Root type must be "doc"`, "/type");
  }

  const attrs = assertObject(root.attrs, "/attrs");
  assertOnlyKeys(attrs, DOC_ATTR_KEYS, "/attrs");
  if (attrs.schemaVersion !== SCHEMA_VERSION) {
    throwError(
      "SCHEMA_VERSION",
      `Unsupported schema version at /attrs/schemaVersion`,
      "/attrs/schemaVersion",
    );
  }

  if (!Array.isArray(root.content) || root.content.length < 1) {
    throwError(
      "VALIDATION",
      `Document must contain at least one block`,
      "/content",
    );
  }

  for (let i = 0; i < root.content.length; i++) {
    const block = root.content[i];
    const blockObj = assertObject(block, `/content/${i}`);
    const blockType = resolveNodeType(blockObj.type, `/content/${i}/type`);
    if (
      blockType === "text" ||
      blockType === "hardBreak" ||
      blockType === "listItem"
    ) {
      throwError(
        "VALIDATION",
        `Invalid top-level block type "${blockType}"`,
        `/content/${i}/type`,
      );
    }
    validateNode(block, `/content/${i}`);
  }
}