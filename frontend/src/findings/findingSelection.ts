// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import { TextSelection } from "@tiptap/pm/state";

import { FINDING_SELECTION_META } from "./findingDecorations";
import type { Finding } from "./findingsSource";
import { firstValidAnchorFrom } from "./marginCardLayout";
import type { TrackedAnchor } from "./liveAnchorTracking";

export function isFindingNavigable(finding: Finding, tracked: readonly TrackedAnchor[]): boolean {
  if (finding.anchors.length === 0) return false;
  return firstValidAnchorFrom(finding, tracked) !== null;
}

/** First valid mapped anchor for a finding, by anchor order (same rule as margin alignment). */
export function primaryValidAnchorRange(
  findingId: string,
  tracked: readonly TrackedAnchor[],
): { from: number; to: number; point: boolean } | null {
  const rows = tracked
    .filter((entry) => entry.findingId === findingId)
    .sort((a, b) => a.order - b.order);
  for (const row of rows) {
    if (row.live === "valid") return { from: row.from, to: row.to, point: row.point };
  }
  return null;
}

/** Select finding in the editor and move the caret/selection to its primary valid anchor; does not change the document. */
export function activateFindingInEditor(
  editor: Editor,
  findingId: string,
  tracked: readonly TrackedAnchor[],
): void {
  const range = primaryValidAnchorRange(findingId, tracked);
  if (!range) return;

  const { from, to, point } = range;
  const selection = point ? TextSelection.create(editor.state.doc, from) : TextSelection.create(editor.state.doc, from, to);

  const tr = editor.state.tr
    .setMeta(FINDING_SELECTION_META, findingId)
    .setMeta("addToHistory", false)
    .setSelection(selection)
    .scrollIntoView();

  editor.view.dispatch(tr);
  editor.commands.focus();
}
