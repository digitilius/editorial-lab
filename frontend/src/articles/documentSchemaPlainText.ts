// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

type DocumentSchema = components["schemas"]["document.schema"];
type InlineNode = { type?: string; text?: string };

function inlinePlain(nodes: InlineNode[] | undefined): string {
  if (!nodes) {
    return "";
  }
  let result = "";
  for (const node of nodes) {
    if (node.type === "text" && typeof node.text === "string") {
      result += node.text;
    } else if (node.type === "hardBreak") {
      result += "\n";
    }
  }
  return result;
}

function blockPlain(block: DocumentSchema["content"][number]): string {
  const type = block.type as string;
  if (
    type === "paragraph" ||
    type === "heading" ||
    type === "codeBlock" ||
    type === "figcaption"
  ) {
    return inlinePlain((block as { content?: InlineNode[] }).content);
  }
  return "";
}

/** Plain text preview for a document.schema payload (block text joined with newlines). */
export function documentSchemaPlainText(doc: DocumentSchema): string {
  const parts: string[] = [];
  for (const block of doc.content ?? []) {
    const text = blockPlain(block);
    if (text.length > 0) {
      parts.push(text);
    }
  }
  return parts.join("\n");
}

/** Plain text for partial multi-block replacement fallback (blocks joined with spaces). */
export function documentSchemaPlainTextSpaced(doc: DocumentSchema): string {
  const parts: string[] = [];
  for (const block of doc.content ?? []) {
    const text = blockPlain(block);
    if (text.length > 0) {
      parts.push(text);
    }
  }
  return parts.join(" ");
}