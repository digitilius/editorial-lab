// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Extension } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { Plugin, PluginKey } from "@tiptap/pm/state";
import type { EditorState, Transaction } from "@tiptap/pm/state";

import { BLOCK_ID_PATTERN, generateBlockId, isBlockNodeType } from "./contract";

const PREVENT_BLOCK_ID_UPDATE = "preventBlockIdUpdate";
// prosemirror-history sets metadata through its private PluginKey, whose string key is "history$".
// A new PluginKey would have a different key, so getMeta must receive the string itself.
const HISTORY_META_KEY = "history$";

export const uniqueBlockIdPreventMeta = PREVENT_BLOCK_ID_UPDATE;

function collectValidBlockIds(doc: ProseMirrorNode, ids: Set<string>): void {
  doc.descendants((node) => {
    if (!isBlockNodeType(node.type.name)) {
      return;
    }
    const blockId = node.attrs.blockId;
    if (typeof blockId === "string" && BLOCK_ID_PATTERN.test(blockId)) {
      ids.add(blockId);
    }
  });
}

function nodeCarriesBlockId(node: ProseMirrorNode): boolean {
  return isBlockNodeType(node.type.name) && node.type.spec.attrs?.blockId !== undefined;
}

function rebalanceBlockIds(
  transactions: readonly Transaction[],
  _oldState: EditorState,
  newState: EditorState,
) {
  if (!transactions.some((tr) => tr.docChanged)) {
    return null;
  }
  if (transactions.some((tr) => tr.getMeta(HISTORY_META_KEY) != null)) {
    return null;
  }
  if (transactions.some((tr) => tr.getMeta(PREVENT_BLOCK_ID_UPDATE))) {
    return null;
  }

  // Reserve every valid id before generating replacements, including ids later in the document.
  const allIds = new Set<string>();
  collectValidBlockIds(newState.doc, allIds);
  const seenInOrder = new Set<string>();

  const updates: { pos: number; attrs: Record<string, unknown> }[] = [];

  // descendants() uses document order, so only later duplicates are replaced.
  newState.doc.descendants((node, pos) => {
    if (!nodeCarriesBlockId(node)) {
      return;
    }
    const current = node.attrs.blockId;
    const keep =
      typeof current === "string" &&
      BLOCK_ID_PATTERN.test(current) &&
      !seenInOrder.has(current);
    if (keep) {
      seenInOrder.add(current);
      allIds.add(current);
      return;
    }
    const newId = generateBlockId(allIds);
    allIds.add(newId);
    seenInOrder.add(newId);
    updates.push({
      pos,
      attrs: { ...node.attrs, blockId: newId },
    });
  });

  if (updates.length === 0) {
    return null;
  }

  const tr = newState.tr;
  // Apply updates backwards so earlier positions remain valid for setNodeMarkup.
  for (let i = updates.length - 1; i >= 0; i--) {
    const update = updates[i]!;
    tr.setNodeMarkup(update.pos, undefined, update.attrs);
  }
  tr.setMeta("addToHistory", false);
  return tr;
}

export const UniqueBlockId = Extension.create({
  name: "uniqueBlockId",

  addProseMirrorPlugins() {
    return [
      new Plugin({
        key: new PluginKey("uniqueBlockId"),
        appendTransaction: rebalanceBlockIds,
      }),
    ];
  },
});