// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";

import { TEXT_BLOCK_TYPES } from "../findings/anchorPositions";
import { extractSelectionAnchor, type SelectionAnchor } from "../findings/selectionAnchor";

export type WriterAttachedSelection = {
  blockRefs: string[];
  quote: string;
  anchor: SelectionAnchor | null;
};

export function extractWriterAttachedSelection(editor: Editor): WriterAttachedSelection | null {
  const { from, to, empty } = editor.state.selection;
  if (empty) {
    return null;
  }

  const quote = editor.state.doc.textBetween(from, to, " ");
  const blockRefs: string[] = [];
  const seen = new Set<string>();

  editor.state.doc.nodesBetween(from, to, (node, pos) => {
    if (!TEXT_BLOCK_TYPES.has(node.type.name)) {
      return;
    }
    const blockId = node.attrs.blockId;
    if (typeof blockId !== "string" || blockId.length === 0) {
      return;
    }
    const contentStart = pos + 1;
    const contentEnd = pos + node.nodeSize - 1;
    if (from >= contentEnd || to <= contentStart) {
      return;
    }
    if (seen.has(blockId)) {
      return;
    }
    seen.add(blockId);
    blockRefs.push(blockId);
  });

  if (blockRefs.length === 0) {
    return null;
  }

  const anchor = blockRefs.length === 1 ? extractSelectionAnchor(editor) : null;
  return { blockRefs, quote, anchor };
}

export const WRITER_REWRITE_PREFILL = "Перепиши выделенный фрагмент";
export const WRITER_STRENGTHEN_PREFILL = "Усиль вывод в выделенном фрагменте";

export function truncateWriterQuote(quote: string, maxLen = 80): string {
  if (quote.length <= maxLen) {
    return quote;
  }
  return `${quote.slice(0, maxLen - 1)}…`;
}