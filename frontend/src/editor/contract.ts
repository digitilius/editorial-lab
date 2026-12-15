// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export const SCHEMA_VERSION = 1;

export const BLOCK_ID_PATTERN = /^b_[0-9a-z]{10}$/;
export const MEDIA_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const BLOCK_ID_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";
const BLOCK_ID_PREFIX = "b_";
const BLOCK_ID_SUFFIX_LENGTH = 10;

/** All node types from the document contract (closed list). */
export const CONTRACT_NODE_TYPES = [
  "doc",
  "paragraph",
  "heading",
  "bulletList",
  "orderedList",
  "listItem",
  "blockquote",
  "codeBlock",
  "figure",
  "image",
  "figcaption",
  "table",
  "tableRow",
  "tableCell",
  "tableHeader",
  "horizontalRule",
  "footnotes",
  "hardBreak",
  "text",
] as const;

export type ContractNodeType = (typeof CONTRACT_NODE_TYPES)[number];

/** Node types implemented in the editor schema. */
export const IMPLEMENTED_NODE_TYPES = new Set<string>([
  "doc",
  "paragraph",
  "heading",
  "bulletList",
  "orderedList",
  "listItem",
  "blockquote",
  "codeBlock",
  "figure",
  "image",
  "figcaption",
  "table",
  "tableRow",
  "tableCell",
  "tableHeader",
  "horizontalRule",
  "footnotes",
  "hardBreak",
  "text",
]);

/** Contract node types not implemented by the editor. */
export const UNSUPPORTED_NODE_TYPES = new Set<string>(
  CONTRACT_NODE_TYPES.filter((t) => !IMPLEMENTED_NODE_TYPES.has(t)),
);

export const CONTRACT_MARK_TYPES = [
  "bold",
  "italic",
  "code",
  "link",
  "strike",
  "subscript",
  "superscript",
] as const;

export type ContractMarkType = (typeof CONTRACT_MARK_TYPES)[number];

/** Node types that never carry {@code attrs.blockId}. */
export const WITHOUT_BLOCK_ID = new Set<string>(["doc", "text", "hardBreak", "image"]);

export const LINK_HREF_PATTERN = /^(https?:|mailto:)/;

export function isBlockNodeType(type: string): boolean {
  return !WITHOUT_BLOCK_ID.has(type);
}

export function generateBlockId(forbidden?: Set<string>): string {
  const forbiddenIds = forbidden ?? new Set<string>();
  for (;;) {
    const candidate = BLOCK_ID_PREFIX + randomBlockIdSuffix();
    if (!forbiddenIds.has(candidate)) {
      return candidate;
    }
  }
}

function randomBlockIdSuffix(): string {
  const bytes = new Uint8Array(BLOCK_ID_SUFFIX_LENGTH);
  crypto.getRandomValues(bytes);
  let suffix = "";
  for (let i = 0; i < BLOCK_ID_SUFFIX_LENGTH; i++) {
    suffix += BLOCK_ID_ALPHABET[bytes[i]! % BLOCK_ID_ALPHABET.length];
  }
  return suffix;
}