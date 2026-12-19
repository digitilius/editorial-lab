// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { getSchema, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { getTextEditorExtensions } from "../editor";
import type { Anchor } from "./findingsSource";

export type AnchorResolutionReason =
  | "lost"
  | "missingBlock"
  | "ambiguousBlock"
  | "notTextBlock"
  | "invalidRange"
  | "quoteMismatch";

export interface ResolvedAnchor {
  status: "resolved";
  from: number;
  to: number;
  point: boolean;
}

export interface UnresolvedAnchor {
  status: "unresolved";
  reason: AnchorResolutionReason;
}

export type AnchorResolution = ResolvedAnchor | UnresolvedAnchor;

export interface AnchorableBlock {
  blockId: string;
  type: string;
  text: string;
  contentStart: number;
  node: ProseMirrorNode;
}

export interface AnchorIndex {
  readonly blocks: ReadonlyMap<string, readonly AnchorableBlock[]>;
}

const schema = getSchema(getTextEditorExtensions());
export const TEXT_BLOCK_TYPES = new Set(["paragraph", "heading", "codeBlock", "figcaption"]);

export function blockInlineText(node: ProseMirrorNode): string {
  let result = "";
  node.forEach((child) => {
    if (child.isText) result += child.text ?? "";
    else if (child.type.name === "hardBreak") result += "\n";
  });
  return result;
}

function offsetToPosition(node: ProseMirrorNode, offset: number): number | null {
  let textPos = 0;
  let pmPos = 0;
  for (let index = 0; index < node.childCount; index++) {
    const child = node.child(index);
    if (child.isText) {
      const length = child.text?.length ?? 0;
      if (offset <= textPos + length) return pmPos + (offset - textPos);
      textPos += length;
    } else {
      const length = child.type.name === "hardBreak" ? 1 : 0;
      if (offset === textPos) return pmPos;
      if (offset === textPos + length) return pmPos + child.nodeSize;
      if (offset > textPos && offset < textPos + length) return null;
      textPos += length;
    }
    pmPos += child.nodeSize;
  }
  return offset === textPos ? pmPos : null;
}

export function positionToOffset(node: ProseMirrorNode, pmPos: number): number | null {
  let textPos = 0;
  let currentPm = 0;
  for (let index = 0; index < node.childCount; index++) {
    const child = node.child(index);
    const childStart = currentPm;
    if (child.isText) {
      const length = child.text?.length ?? 0;
      if (pmPos >= childStart && pmPos <= childStart + length) return textPos + (pmPos - childStart);
      textPos += length;
    } else if (child.type.name === "hardBreak") {
      const length = 1;
      if (pmPos === childStart) return textPos;
      if (pmPos === childStart + child.nodeSize) return textPos + length;
      if (pmPos > childStart && pmPos < childStart + child.nodeSize) return null;
      textPos += length;
    }
    currentPm += child.nodeSize;
  }
  return pmPos === currentPm ? textPos : null;
}

export function validateLiveMappedRange(
  index: AnchorIndex,
  anchor: Anchor,
  from: number,
  to: number,
  point: boolean,
): boolean {
  if (anchor.status === "lost") return false;
  const candidates = index.blocks.get(anchor.blockId);
  if (!candidates || candidates.length !== 1) return false;
  const block = candidates[0]!;
  if (!TEXT_BLOCK_TYPES.has(block.type)) return false;
  const contentEnd = block.contentStart + block.node.content.size;
  if (from < block.contentStart || to > contentEnd) return false;
  if (point) {
    if (from !== to) return false;
  } else if (from >= to) return false;

  const relFrom = from - block.contentStart;
  const relTo = to - block.contentStart;
  const start = positionToOffset(block.node, relFrom);
  const end = positionToOffset(block.node, relTo);
  if (start === null || end === null) return false;
  if (point && (anchor.start !== anchor.end || start !== end)) return false;
  if (!point && start >= end) return false;
  return block.text.slice(start, end) === anchor.quote;
}

export function buildAnchorIndex(editorJson: JSONContent): AnchorIndex {
  const doc = schema.nodeFromJSON(editorJson);
  const blocks = new Map<string, AnchorableBlock[]>();
  doc.descendants((node, pos) => {
    const blockId = node.attrs.blockId;
    if (typeof blockId !== "string") return;
    const list = blocks.get(blockId) ?? [];
    list.push({ blockId, type: node.type.name, text: blockInlineText(node), contentStart: pos + 1, node });
    blocks.set(blockId, list);
  });
  return { blocks };
}

export function resolveAnchor(index: AnchorIndex, anchor: Anchor): AnchorResolution {
  if (anchor.status === "lost") return { status: "unresolved", reason: "lost" };
  const candidates = index.blocks.get(anchor.blockId);
  if (!candidates || candidates.length === 0) return { status: "unresolved", reason: "missingBlock" };
  if (candidates.length > 1) return { status: "unresolved", reason: "ambiguousBlock" };
  const block = candidates[0]!;
  if (!TEXT_BLOCK_TYPES.has(block.type)) return { status: "unresolved", reason: "notTextBlock" };

  const { start, end } = anchor;
  if (
    !Number.isInteger(start) ||
    !Number.isInteger(end) ||
    start < 0 ||
    end < start ||
    end > block.text.length
  ) {
    return { status: "unresolved", reason: "invalidRange" };
  }
  if (block.text.slice(start, end) !== anchor.quote) {
    return { status: "unresolved", reason: "quoteMismatch" };
  }
  const from = offsetToPosition(block.node, start);
  const to = offsetToPosition(block.node, end);
  if (from === null || to === null) return { status: "unresolved", reason: "invalidRange" };
  return { status: "resolved", from: block.contentStart + from, to: block.contentStart + to, point: start === end };
}

export function resolveAnchorInDocument(editorJson: JSONContent, anchor: Anchor): AnchorResolution {
  return resolveAnchor(buildAnchorIndex(editorJson), anchor);
}
