// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { getSchema, type JSONContent } from "@tiptap/core";

import type { components } from "../api/schema.d.ts";
import { BLOCK_ID_PATTERN, LINK_HREF_PATTERN, SCHEMA_VERSION } from "./contract.ts";
import { DocumentMappingError } from "./errors.ts";
import { getTextEditorExtensions } from "./extensions.ts";
import { validateDocumentStructure } from "./validate.ts";

type DocumentSchema = components["schemas"]["document.schema"];

export type DocumentJson = Pick<DocumentSchema, "type" | "attrs" | "content">;

type JsonObject = Record<string, unknown>;

function validationError(message: string, pointer: string): never {
  throw new DocumentMappingError("VALIDATION", message, [{ message, pointer }]);
}

export function fromDocument(input: unknown): JSONContent {
  validateDocumentStructure(input);
  const schema = getSchema(getTextEditorExtensions({ uniqueBlockId: false }));
  try {
    const node = schema.nodeFromJSON(input as JSONContent);
    node.check();
    return structuredClone(node.toJSON()) as JSONContent;
  } catch (error) {
    if (error instanceof RangeError) {
      const message = error.message || "Document failed schema check";
      throw new DocumentMappingError("VALIDATION", message, [
        { message, pointer: "" },
      ]);
    }
    throw error;
  }
}

function requireBlockId(attrs: JsonObject, pointer: string): string {
  const blockId = attrs.blockId;
  if (typeof blockId !== "string" || !BLOCK_ID_PATTERN.test(blockId)) {
    validationError(`Missing or invalid blockId at ${pointer}`, pointer);
  }
  return blockId;
}

type SerializedMark =
  | { type: "bold" }
  | { type: "italic" }
  | { type: "code" }
  | { type: "strike" }
  | { type: "subscript" }
  | { type: "superscript" }
  | { type: "link"; attrs: { href: string; title?: string } };

function serializeMarks(marks: JSONContent["marks"] | undefined): SerializedMark[] | undefined {
  if (!marks || marks.length === 0) {
    return undefined;
  }
  const out: SerializedMark[] = [];
  for (const mark of marks) {
    if (mark.type === "link") {
      const href = mark.attrs?.href;
      if (typeof href !== "string" || !LINK_HREF_PATTERN.test(href)) {
        continue;
      }
      const linkMark: SerializedMark = {
        type: "link",
        attrs: { href },
      };
      const title = mark.attrs?.title;
      if (typeof title === "string" && title.length > 0) {
        linkMark.attrs.title = title;
      }
      out.push(linkMark);
      continue;
    }
    if (
      mark.type === "bold" ||
      mark.type === "italic" ||
      mark.type === "code" ||
      mark.type === "strike" ||
      mark.type === "subscript" ||
      mark.type === "superscript"
    ) {
      out.push({ type: mark.type });
    }
  }
  if (out.length === 0) {
    return undefined;
  }
  return out;
}

function serializeInline(content: JSONContent[] | undefined, basePointer: string) {
  if (!content || content.length === 0) {
    return undefined;
  }
  const inlineOut: object[] = [];
  for (let i = 0; i < content.length; i++) {
    const node = content[i]!;
    const pointer = `${basePointer}/${i}`;
    if (node.type === "hardBreak") {
      inlineOut.push({ type: "hardBreak" });
      continue;
    }
    if (node.type !== "text" || typeof node.text !== "string" || node.text.length === 0) {
      validationError(`Invalid text node at ${pointer}`, pointer);
    }
    const textNode: JsonObject = { type: "text", text: node.text };
    const marks = serializeMarks(node.marks);
    if (marks) {
      textNode.marks = marks;
    }
    inlineOut.push(textNode);
  }
  return inlineOut;
}

function serializeBlock(node: JSONContent, pointer: string): object {
  const attrsIn = (node.attrs ?? {}) as JsonObject;
  switch (node.type) {
    case "paragraph": {
      const attrs = { blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`) };
      const content = serializeInline(node.content, `${pointer}/content`);
      return content ? { type: "paragraph", attrs, content } : { type: "paragraph", attrs };
    }
    case "heading": {
      const attrs = {
        blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`),
        level: attrsIn.level,
      };
      if (
        typeof attrs.level !== "number" ||
        !Number.isInteger(attrs.level) ||
        attrs.level < 1 ||
        attrs.level > 4
      ) {
        validationError(`Invalid heading level at ${pointer}`, `${pointer}/attrs/level`);
      }
      const content = serializeInline(node.content, `${pointer}/content`);
      return content ? { type: "heading", attrs, content } : { type: "heading", attrs };
    }
    case "bulletList": {
      const attrs = { blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`) };
      const content = serializeListItems(node.content, `${pointer}/content`);
      return { type: "bulletList", attrs, content };
    }
    case "orderedList": {
      const attrs: { blockId: string; start?: number } = {
        blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`),
      };
      const start = attrsIn.start;
      if (typeof start === "number" && Number.isInteger(start) && start !== 1) {
        attrs.start = start;
      }
      const content = serializeListItems(node.content, `${pointer}/content`);
      return { type: "orderedList", attrs, content };
    }
    case "listItem": {
      const attrs = { blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`) };
      const content = serializeListItemContent(node.content, `${pointer}/content`);
      return { type: "listItem", attrs, content };
    }
    case "blockquote": {
      const attrs = { blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`) };
      const content = serializeBlockquoteContent(node.content, `${pointer}/content`);
      return { type: "blockquote", attrs, content };
    }
    case "codeBlock": {
      const attrs: { blockId: string; language?: string } = {
        blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`),
      };
      const language = attrsIn.language;
      if (typeof language === "string" && language.length > 0) {
        attrs.language = language;
      }
      const content = serializeCodeBlockContent(node.content, `${pointer}/content`);
      return content ? { type: "codeBlock", attrs, content } : { type: "codeBlock", attrs };
    }
    case "horizontalRule": {
      const attrs = { blockId: requireBlockId(attrsIn, `${pointer}/attrs/blockId`) };
      return { type: "horizontalRule", attrs };
    }
    default:
      validationError(`Unsupported block type "${String(node.type)}"`, `${pointer}/type`);
  }
}

function serializeListItems(
  content: JSONContent[] | undefined,
  pointer: string,
): object[] {
  if (!content || content.length === 0) {
    validationError(`List must have list items`, pointer);
  }
  return content.map((item, index) => serializeBlock(item, `${pointer}/${index}`));
}

function serializeListItemContent(
  content: JSONContent[] | undefined,
  pointer: string,
): object[] {
  if (!content || content.length === 0) {
    validationError(`listItem must have content`, pointer);
  }
  return content.map((child, index) => {
    const childPointer = `${pointer}/${index}`;
    if (
      child.type === "paragraph" ||
      child.type === "bulletList" ||
      child.type === "orderedList"
    ) {
      return serializeBlock(child, childPointer);
    }
    validationError(`Invalid listItem child`, `${childPointer}/type`);
  });
}

function serializeBlockquoteContent(
  content: JSONContent[] | undefined,
  pointer: string,
): object[] {
  if (!content || content.length === 0) {
    validationError(`blockquote must have content`, pointer);
  }
  return serializeListItemContent(content, pointer);
}

function serializeCodeBlockContent(
  content: JSONContent[] | undefined,
  pointer: string,
): object[] | undefined {
  if (!content || content.length === 0) {
    return undefined;
  }
  const lines: object[] = [];
  for (let i = 0; i < content.length; i++) {
    const child = content[i]!;
    const childPointer = `${pointer}/${i}`;
    if (child.type !== "text" || typeof child.text !== "string") {
      validationError(`codeBlock may only contain text`, childPointer);
    }
    if (child.marks && child.marks.length > 0) {
      validationError(`codeBlock text must not have marks`, `${childPointer}/marks`);
    }
    lines.push({ type: "text", text: child.text });
  }
  return lines;
}

export function toDocument(editorJson: JSONContent): DocumentJson {
  if (editorJson.type !== "doc") {
    validationError(`Root type must be doc`, "/type");
  }
  const content = editorJson.content;
  if (!content || content.length === 0) {
    validationError(`Document must contain blocks`, "/content");
  }
  const serializedContent = content.map((block, index) =>
    serializeBlock(block, `/content/${index}`),
  );
  return {
    type: "doc",
    attrs: { schemaVersion: SCHEMA_VERSION },
    content: serializedContent as DocumentJson["content"],
  };
}