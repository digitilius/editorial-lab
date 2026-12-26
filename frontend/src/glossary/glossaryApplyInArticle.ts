// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";

import { applyBatchAutoFixes, type AutoFixCandidate } from "../findings/autoFix";
import { isFindingOpenForDecision } from "../findings/findingDecisionUtils";
import type { Finding } from "../findings/findingsApi";
import type { TrackedAnchor } from "../findings/liveAnchorTracking";

function pickValidTrackedRow(finding: Finding, tracked: readonly TrackedAnchor[]): TrackedAnchor | null {
  const rows = tracked.filter(
    (entry) =>
      entry.findingId === finding.id && entry.live === "valid" && !entry.point && entry.from < entry.to,
  );
  if (rows.length !== 1) return null;
  return rows[0]!;
}

export function planGlossaryApplyInArticle(
  editor: Editor | null,
  entryId: string,
  replace: string,
  findings: readonly Finding[],
  tracked: readonly TrackedAnchor[],
): AutoFixCandidate[] {
  if (!editor?.isEditable || !replace.trim()) return [];

  const candidates: AutoFixCandidate[] = [];
  for (const finding of findings) {
    if (finding.glossaryEntryId !== entryId || !isFindingOpenForDecision(finding)) continue;
    if (finding.anchors.length !== 1) continue;
    if (finding.anchors[0]!.status === "relocated") continue;
    const row = pickValidTrackedRow(finding, tracked);
    if (!row) continue;
    const slice = editor.state.doc.textBetween(row.from, row.to, "");
    if (slice === replace) continue;
    candidates.push({
      finding,
      from: row.from,
      to: row.to,
      replace,
      relocated: false,
    });
  }

  const sorted = [...candidates].sort((left, right) => left.from - right.from);
  const nonOverlapping: AutoFixCandidate[] = [];
  let previousEnd = -1;
  for (const candidate of sorted) {
    if (nonOverlapping.length > 0 && candidate.from < previousEnd) continue;
    nonOverlapping.push(candidate);
    previousEnd = candidate.to;
  }

  return [...nonOverlapping].sort((left, right) => right.from - left.from);
}

export function applyGlossaryInArticle(
  editor: Editor,
  applicable: readonly AutoFixCandidate[],
): number {
  return applyBatchAutoFixes(editor, applicable).length;
}