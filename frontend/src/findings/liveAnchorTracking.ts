// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import type { Transaction } from "@tiptap/pm/state";
import {
  buildAnchorIndex,
  resolveAnchor,
  validateLiveMappedRange,
  type AnchorIndex,
} from "./anchorPositions";
import type { ResolvedAnchorHit } from "./findingDecorations";
import type { Anchor, Finding, FindingSeverity } from "./findingsSource";

export type AnchorLiveStatus = "valid" | "changed" | "unresolved";

export interface TrackedAnchor {
  findingId: string;
  order: number;
  severity: FindingSeverity;
  anchor: Anchor;
  from: number;
  to: number;
  point: boolean;
  live: AnchorLiveStatus;
}

export type FindingLivePresentation = "valid" | "partial" | "changed" | "none";

export function seedTrackedAnchors(findings: readonly Finding[], doc: ProseMirrorNode): TrackedAnchor[] {
  const index = buildAnchorIndex(doc.toJSON() as JSONContent);
  const tracked: TrackedAnchor[] = [];
  let order = 0;
  for (const finding of findings) {
    for (const anchor of finding.anchors) {
      const resolution = resolveAnchor(index, anchor);
      if (resolution.status === "resolved") {
        tracked.push({
          findingId: finding.id,
          order,
          severity: finding.severity,
          anchor,
          from: resolution.from,
          to: resolution.to,
          point: resolution.point,
          live: "valid",
        });
      } else {
        tracked.push({
          findingId: finding.id,
          order,
          severity: finding.severity,
          anchor,
          from: 0,
          to: 0,
          point: anchor.start === anchor.end,
          live: "unresolved",
        });
      }
      order++;
    }
  }
  return tracked;
}

/** Map valid anchors through the step mapping (assoc keeps inserts at range edges outside the highlight). */
export function mapValidAnchors(tracked: readonly TrackedAnchor[], mapping: Transaction["mapping"]): TrackedAnchor[] {
  return tracked.map((entry) => {
    if (entry.live !== "valid") return entry;
    const from = mapping.map(entry.from, 1);
    const to = entry.point ? from : mapping.map(entry.to, -1);
    return { ...entry, from, to };
  });
}

export function revalidateMappedAnchors(tracked: readonly TrackedAnchor[], index: AnchorIndex): TrackedAnchor[] {
  return tracked.map((entry) => {
    if (entry.live !== "valid") return entry;
    if (validateLiveMappedRange(index, entry.anchor, entry.from, entry.to, entry.point)) return entry;
    return { ...entry, live: "changed" };
  });
}

/** Re-resolve original anchors for entries that were changed or still unresolved (e.g. undo). */
export function restoreAnchors(tracked: readonly TrackedAnchor[], index: AnchorIndex): TrackedAnchor[] {
  return tracked.map((entry) => {
    if (entry.live !== "changed" && entry.live !== "unresolved") return entry;
    const resolution = resolveAnchor(index, entry.anchor);
    if (resolution.status !== "resolved") return entry;
    return {
      ...entry,
      from: resolution.from,
      to: resolution.to,
      point: resolution.point,
      live: "valid",
    };
  });
}

export function applyLiveTracking(
  tr: Transaction,
  tracked: readonly TrackedAnchor[],
  doc: ProseMirrorNode,
): TrackedAnchor[] {
  if (!tr.docChanged) return [...tracked];
  const index = buildAnchorIndex(doc.toJSON() as JSONContent);
  return restoreAnchors(revalidateMappedAnchors(mapValidAnchors(tracked, tr.mapping), index), index);
}

export function trackedToResolvedHits(tracked: readonly TrackedAnchor[]): ResolvedAnchorHit[] {
  return tracked
    .filter((entry) => entry.live === "valid")
    .map(({ findingId, severity, order, from, to, point }) => ({ findingId, severity, order, from, to, point }));
}

export function computeLivePresentation(
  findings: readonly Finding[],
  tracked: readonly TrackedAnchor[],
): ReadonlyMap<string, FindingLivePresentation> {
  const byFinding = new Map<string, TrackedAnchor[]>();
  for (const entry of tracked) {
    const list = byFinding.get(entry.findingId) ?? [];
    list.push(entry);
    byFinding.set(entry.findingId, list);
  }
  const result = new Map<string, FindingLivePresentation>();
  for (const finding of findings) {
    const anchors = byFinding.get(finding.id) ?? [];
    if (finding.anchors.length === 0) {
      result.set(finding.id, "none");
      continue;
    }
    const valid = anchors.filter((a) => a.live === "valid").length;
    const changed = anchors.filter((a) => a.live === "changed").length;
    if (valid > 0 && changed > 0) result.set(finding.id, "partial");
    else if (valid === 0 && changed > 0) result.set(finding.id, "changed");
    else result.set(finding.id, "valid");
  }
  return result;
}