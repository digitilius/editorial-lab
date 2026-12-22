// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor, JSONContent } from "@tiptap/core";

import type { components } from "../api/schema";
import { DocumentMappingError, fromDocument } from "../editor";
import { buildAnchorIndex, resolveAnchor } from "../findings/anchorPositions";
import {
  documentSchemaPlainText,
  documentSchemaPlainTextSpaced,
} from "./documentSchemaPlainText";

type ProposedChange = components["schemas"]["ProposedChange"];


export type ApplyProposedChangeResult =
  | { ok: true }
  | {
      ok: false;
      reason:
        | "noEditor"
        | "notEditable"
        | "badProposal"
        | "unresolvedAnchor"
        | "mappingError"
        | "applyFailed";
    };

function replacementJson(replacement: ProposedChange["replacement"]): JSONContent | null {
  try {
    return fromDocument(replacement);
  } catch (error) {
    if (error instanceof DocumentMappingError) {
      return null;
    }
    throw error;
  }
}

function isReplacementEmpty(replacement: ProposedChange["replacement"]): boolean {
  return documentSchemaPlainText(replacement).length === 0;
}

function isSingleParagraphReplacement(replacement: ProposedChange["replacement"]): boolean {
  const content = replacement.content;
  return content?.length === 1 && content[0]?.type === "paragraph";
}

export function applyProposedChangeFailureMessage(
  reason: Exclude<ApplyProposedChangeResult, { ok: true }>["reason"],
): string {
  switch (reason) {
    case "noEditor":
      return "Редактор недоступен";
    case "notEditable":
      return "Редактор недоступен для правок";
    case "badProposal":
      return "Некорректное предложение правки";
    case "unresolvedAnchor":
      return "Фрагмент изменился, правку нельзя применить";
    case "mappingError":
      return "Не удалось разобрать текст правки";
    case "applyFailed":
      return "Не удалось применить правку в тексте";
    default:
      return "Не удалось применить правку";
  }
}

export function applyProposedChange(editor: Editor, proposedChange: ProposedChange): ApplyProposedChangeResult {
  if (!editor) {
    return { ok: false, reason: "noEditor" };
  }
  if (!editor.isEditable) {
    return { ok: false, reason: "notEditable" };
  }
  if (!proposedChange.anchors || proposedChange.anchors.length !== 1) {
    return { ok: false, reason: "badProposal" };
  }

  const anchor = proposedChange.anchors[0]!;
  const index = buildAnchorIndex(editor.getJSON());
  const resolution = resolveAnchor(index, anchor);
  if (resolution.status !== "resolved" || resolution.point) {
    return { ok: false, reason: "unresolvedAnchor" };
  }

  const { from, to } = resolution;
  const replacementDoc = proposedChange.replacement;
  const replacementEmpty = isReplacementEmpty(replacementDoc);
  // An empty replacement deletes the range; it needs no document mapping (an empty paragraph may carry no content).
  const mapped = replacementEmpty ? null : replacementJson(replacementDoc);
  if (!replacementEmpty && mapped === null) {
    return { ok: false, reason: "mappingError" };
  }

  let tr = editor.state.tr;

  if (replacementEmpty) {
    tr = tr.delete(from, to);
  } else if (isSingleParagraphReplacement(replacementDoc)) {
    const paragraph = editor.schema.nodeFromJSON(mapped!.content![0]!);
    tr = tr.replaceWith(from, to, paragraph.content);
  } else {
    const candidates = index.blocks.get(anchor.blockId);
    const block = candidates?.length === 1 ? candidates[0]! : null;
    const spansWholeBlock =
      block != null && anchor.start === 0 && anchor.end === block.text.length;

    if (spansWholeBlock && (replacementDoc.content?.length ?? 0) >= 1) {
      const blockStart = block.contentStart - 1;
      const blockEnd = blockStart + block.node.nodeSize;
      const nodes = (mapped!.content ?? []).map((child) => editor.schema.nodeFromJSON(child));
      tr = tr.replaceWith(blockStart, blockEnd, nodes);
    } else {
      const plain = documentSchemaPlainTextSpaced(replacementDoc);
      tr = tr.insertText(plain, from, to);
    }
  }

  if (!tr.docChanged) {
    return { ok: false, reason: "applyFailed" };
  }

  editor.view.dispatch(tr);
  return { ok: true };
}