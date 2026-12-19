// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";

import { isFindingOpenForDecision } from "./findingDecisionUtils";
import type { Finding } from "./findingsApi";
import type { TrackedAnchor } from "./liveAnchorTracking";

export type AutoFixCandidate = {
  finding: Finding;
  from: number;
  to: number;
  replace: string;
  relocated: boolean;
};

export type BatchAutoFixPlan = {
  applicable: AutoFixCandidate[];
  skippedRelocated: number;
  skippedOverlap: number;
  skippedUnavailable: number;
};

function pickValidTrackedRow(finding: Finding, tracked: readonly TrackedAnchor[]): TrackedAnchor | null {
  const rows = tracked.filter(
    (entry) =>
      entry.findingId === finding.id && entry.live === "valid" && !entry.point && entry.from < entry.to,
  );
  if (rows.length !== 1) return null;
  return rows[0]!;
}

function buildAutoFixCandidate(
  finding: Finding,
  tracked: readonly TrackedAnchor[],
  options: { includeRelocated: boolean },
): AutoFixCandidate | null {
  if (!isFindingOpenForDecision(finding)) return null;
  if (!finding.autoFix) return null;
  const replace = finding.suggestion?.replace;
  if (typeof replace !== "string") return null;
  if (finding.anchors.length !== 1) return null;

  const relocated = finding.anchors[0]!.status === "relocated";
  if (relocated && !options.includeRelocated) return null;

  const row = pickValidTrackedRow(finding, tracked);
  if (!row) return null;

  return {
    finding,
    from: row.from,
    to: row.to,
    replace,
    relocated,
  };
}

export function resolveAutoFixCandidate(
  finding: Finding,
  tracked: readonly TrackedAnchor[],
): AutoFixCandidate | null {
  return buildAutoFixCandidate(finding, tracked, { includeRelocated: true });
}

function isRangeApplicable(editor: Editor, from: number, to: number): boolean {
  if (!editor.isEditable) return false;
  const docSize = editor.state.doc.content.size;
  if (from < 0 || to > docSize || from >= to) return false;
  return true;
}

function applyReplaceToTransaction(
  editor: Editor,
  candidate: AutoFixCandidate,
  transaction = editor.state.tr,
): typeof transaction | null {
  if (!isRangeApplicable(editor, candidate.from, candidate.to)) return null;
  if (candidate.replace.length > 0) {
    return transaction.insertText(candidate.replace, candidate.from, candidate.to);
  }
  return transaction.delete(candidate.from, candidate.to);
}

export function applySingleAutoFix(editor: Editor, candidate: AutoFixCandidate): boolean {
  const tr = applyReplaceToTransaction(editor, candidate);
  if (!tr) return false;
  const changed = tr.docChanged;
  editor.view.dispatch(tr);
  return changed;
}

export function planBatchAutoFixes(
  findings: readonly Finding[],
  tracked: readonly TrackedAnchor[],
): BatchAutoFixPlan {
  let skippedRelocated = 0;
  let skippedUnavailable = 0;
  const working: AutoFixCandidate[] = [];

  for (const finding of findings) {
    if (!isFindingOpenForDecision(finding)) continue;
    if (!finding.autoFix) continue;
    if (typeof finding.suggestion?.replace !== "string") continue;
    if (finding.anchors.length !== 1) continue;

    if (finding.anchors[0]!.status === "relocated") {
      skippedRelocated += 1;
      continue;
    }

    const candidate = buildAutoFixCandidate(finding, tracked, { includeRelocated: true });
    if (!candidate) {
      skippedUnavailable += 1;
      continue;
    }
    working.push(candidate);
  }

  working.sort((left, right) => left.from - right.from);

  let skippedOverlap = 0;
  const nonOverlapping: AutoFixCandidate[] = [];
  let previousEnd = -1;
  for (const candidate of working) {
    if (nonOverlapping.length > 0 && candidate.from < previousEnd) {
      skippedOverlap += 1;
      continue;
    }
    nonOverlapping.push(candidate);
    previousEnd = candidate.to;
  }

  const applicable = [...nonOverlapping].sort((left, right) => right.from - left.from);

  return {
    applicable,
    skippedRelocated,
    skippedOverlap,
    skippedUnavailable,
  };
}

export function applyBatchAutoFixes(editor: Editor, applicable: readonly AutoFixCandidate[]): string[] {
  if (!editor.isEditable || applicable.length === 0) return [];

  const ordered = [...applicable].sort((left, right) => right.from - left.from);
  let tr = editor.state.tr;
  const applied: string[] = [];

  for (const candidate of ordered) {
    const next = applyReplaceToTransaction(editor, candidate, tr);
    if (!next) continue;
    tr = next;
    applied.push(candidate.finding.id);
  }

  if (applied.length === 0) return [];
  editor.view.dispatch(tr);
  return applied;
}