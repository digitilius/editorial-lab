// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import type { Node as ProseMirrorNode, ResolvedPos } from "@tiptap/pm/model";

import {
  blockInlineText,
  positionToOffset,
  TEXT_BLOCK_TYPES,
} from "./anchorPositions";

export type SelectionAnchor = { blockId: string; start: number; end: number; quote: string };

interface TextBlockMatch {
  node: ProseMirrorNode;
  contentStart: number;
  depth: number;
}

function findTextBlock($pos: ResolvedPos): TextBlockMatch | null {
  for (let depth = $pos.depth; depth >= 1; depth--) {
    const node = $pos.node(depth);
    if (!TEXT_BLOCK_TYPES.has(node.type.name)) continue;
    const blockId = node.attrs.blockId;
    if (typeof blockId !== "string" || blockId.length === 0) continue;
    return { node, contentStart: $pos.start(depth), depth };
  }
  return null;
}

export function extractSelectionAnchor(editor: Editor): SelectionAnchor | null {
  const { from, to, empty } = editor.state.selection;
  if (empty) return null;

  const $from = editor.state.doc.resolve(from);
  const $to = editor.state.doc.resolve(to);
  const fromBlock = findTextBlock($from);
  const toBlock = findTextBlock($to);
  if (!fromBlock || !toBlock) return null;
  if ($from.before(fromBlock.depth) !== $to.before(toBlock.depth)) return null;

  const blockId = fromBlock.node.attrs.blockId as string;
  const relFrom = from - fromBlock.contentStart;
  const relTo = to - fromBlock.contentStart;
  const start = positionToOffset(fromBlock.node, relFrom);
  const end = positionToOffset(fromBlock.node, relTo);
  if (start === null || end === null || start >= end) return null;

  const quote = blockInlineText(fromBlock.node).slice(start, end);
  return { blockId, start, end, quote };
}