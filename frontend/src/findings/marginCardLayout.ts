// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import type { Finding } from "./findingsSource";
import type { TrackedAnchor } from "./liveAnchorTracking";

export type MarginCardLayoutInput = {
  id: string;
  desiredTop: number;
  height: number;
  sortKey: number;
};

export const DEFAULT_MARGIN_CARD_GAP_PX = 8;
export const FINDINGS_MARGIN_NARROW_MEDIA = "(max-width: 47.9375em)";

/** Sort by desiredTop, then sortKey; push down so each top >= prev bottom + gap. */
export function resolveMarginCardTops(
  items: readonly MarginCardLayoutInput[],
  gap: number = DEFAULT_MARGIN_CARD_GAP_PX,
): ReadonlyMap<string, number> {
  const sorted = [...items].sort((a, b) => a.desiredTop - b.desiredTop || a.sortKey - b.sortKey);
  const tops = new Map<string, number>();
  let cursor = Number.NEGATIVE_INFINITY;
  for (const item of sorted) {
    const top = Math.max(item.desiredTop, cursor === Number.NEGATIVE_INFINITY ? item.desiredTop : cursor + gap);
    tops.set(item.id, top);
    cursor = top + item.height;
  }
  return tops;
}

export function firstValidAnchorFrom(finding: Finding, tracked: readonly TrackedAnchor[]): number | null {
  const rows = tracked
    .filter((entry) => entry.findingId === finding.id)
    .sort((a, b) => a.order - b.order);
  for (const row of rows) {
    if (row.live === "valid") return row.from;
  }
  return null;
}

export type AnchoredMarginPartition = {
  alignable: Finding[];
  detached: Finding[];
};

export function partitionAnchoredMarginFindings(
  anchored: readonly Finding[],
  tracked: readonly TrackedAnchor[],
): AnchoredMarginPartition {
  const alignable: Finding[] = [];
  const detached: Finding[] = [];
  for (const finding of anchored) {
    if (firstValidAnchorFrom(finding, tracked) !== null) alignable.push(finding);
    else detached.push(finding);
  }
  return { alignable, detached };
}

function safeEditorDom(editor: Editor): HTMLElement | null {
  try {
    return editor.view.dom;
  } catch {
    return null;
  }
}

function layoutRootOffset(root: HTMLElement): number {
  const rect = root.getBoundingClientRect();
  return rect.top + root.scrollTop;
}

function desiredTopForFrom(editor: Editor, layoutRoot: HTMLElement, from: number): number | null {
  try {
    const coords = editor.view.coordsAtPos(from, 1);
    return coords.top - layoutRootOffset(layoutRoot);
  } catch {
    return null;
  }
}

export type UseFindingMarginLayoutArgs = {
  editor: Editor | null;
  alignableFindings: readonly Finding[];
  tracked: readonly TrackedAnchor[];
  narrow: boolean;
  layoutRoot: HTMLElement | null;
  laneRoot: HTMLElement | null;
  cardHeights: ReadonlyMap<string, number>;
};

export type FindingMarginLayout = {
  cardTops: ReadonlyMap<string, number>;
  laneMinHeight: number;
};

export function computeFindingMarginLayout({
  editor,
  alignableFindings,
  tracked,
  narrow,
  layoutRoot,
  cardHeights,
}: UseFindingMarginLayoutArgs): FindingMarginLayout {
  if (narrow || !editor || !layoutRoot || alignableFindings.length === 0) {
    return { cardTops: new Map(), laneMinHeight: 0 };
  }
  const inputs: MarginCardLayoutInput[] = [];
  alignableFindings.forEach((finding, sortKey) => {
    const from = firstValidAnchorFrom(finding, tracked);
    if (from === null) return;
    const desiredTop = desiredTopForFrom(editor, layoutRoot, from);
    if (desiredTop === null) return;
    const height = cardHeights.get(finding.id) ?? 0;
    inputs.push({ id: finding.id, desiredTop, height, sortKey });
  });
  const cardTops = resolveMarginCardTops(inputs);
  let laneMinHeight = 0;
  for (const [id, top] of cardTops) {
    laneMinHeight = Math.max(laneMinHeight, top + (cardHeights.get(id) ?? 0));
  }
  return { cardTops, laneMinHeight };
}

export function useFindingMarginLayout(args: UseFindingMarginLayoutArgs): FindingMarginLayout {
  const [tick, setTick] = useState(0);
  const rafRef = useRef<number | null>(null);

  const schedule = useCallback(() => {
    if (rafRef.current !== null) cancelAnimationFrame(rafRef.current);
    rafRef.current = requestAnimationFrame(() => {
      rafRef.current = null;
      setTick((value) => value + 1);
    });
  }, []);

  const { editor, narrow, layoutRoot, laneRoot } = args;

  useEffect(() => {
    if (!editor) return;
    const onTransaction = () => schedule();
    editor.on("transaction", onTransaction);
    return () => {
      editor.off("transaction", onTransaction);
    };
  }, [editor, schedule]);

  useEffect(() => {
    if (narrow) return;
    // editor.view throws until the editor is mounted; retry when it mounts (create) below.
    const editorDom = editor && !editor.isDestroyed && editor.view ? safeEditorDom(editor) : null;
    const roots = [layoutRoot, laneRoot, editorDom].filter(Boolean) as HTMLElement[];
    if (roots.length === 0) return;
    const ro = new ResizeObserver(() => schedule());
    for (const root of roots) ro.observe(root);
    if (editor && !editorDom) {
      // The tick re-render re-runs this effect once the view exists.
      const onCreate = () => schedule();
      editor.on("create", onCreate);
      return () => {
        ro.disconnect();
        editor.off("create", onCreate);
      };
    }
    return () => ro.disconnect();
  }, [editor, narrow, layoutRoot, laneRoot, schedule, tick]);

  useEffect(() => {
    if (narrow || !layoutRoot) return;
    const onLoad = () => schedule();
    layoutRoot.addEventListener("load", onLoad, true);
    window.addEventListener("resize", onLoad);
    return () => {
      layoutRoot.removeEventListener("load", onLoad, true);
      window.removeEventListener("resize", onLoad);
    };
  }, [narrow, layoutRoot, schedule]);

  useEffect(() => {
    schedule();
  }, [
    args.alignableFindings,
    args.tracked,
    args.cardHeights,
    narrow,
    editor,
    layoutRoot,
    laneRoot,
    schedule,
  ]);

  const { alignableFindings, tracked, cardHeights } = args;
  return useMemo(
    () =>
      computeFindingMarginLayout({
        editor,
        alignableFindings,
        tracked,
        narrow,
        layoutRoot,
        laneRoot,
        cardHeights,
      }),
    // tick batches layout-affecting DOM updates that do not change the other deps.
    // eslint-disable-next-line react-hooks/exhaustive-deps -- tick intentionally invalidates layout
    [alignableFindings, tracked, cardHeights, editor, narrow, layoutRoot, laneRoot, tick],
  );
}

export function useCardHeightMap(): {
  cardHeights: ReadonlyMap<string, number>;
  observeCard: (id: string, el: HTMLElement | null) => void;
} {
  const [heights, setHeights] = useState<Map<string, number>>(() => new Map());
  const observersRef = useRef(new Map<string, ResizeObserver>());

  const observeCard = useCallback((id: string, el: HTMLElement | null) => {
    const prev = observersRef.current.get(id);
    if (prev) {
      prev.disconnect();
      observersRef.current.delete(id);
    }
    if (!el) {
      setHeights((map) => {
        if (!map.has(id)) return map;
        const next = new Map(map);
        next.delete(id);
        return next;
      });
      return;
    }
    const ro = new ResizeObserver((entries) => {
      // Border box: contentRect excludes the card padding and border.
      const entry = entries[0];
      const borderBox = entry?.borderBoxSize?.[0]?.blockSize;
      const height = borderBox ?? (entry?.target as HTMLElement | undefined)?.offsetHeight ?? 0;
      setHeights((map) => {
        if (map.get(id) === height) return map;
        const next = new Map(map);
        next.set(id, height);
        return next;
      });
    });
    ro.observe(el);
    observersRef.current.set(id, ro);
  }, []);

  useEffect(() => {
    const observers = observersRef.current;
    return () => {
      for (const ro of observers.values()) ro.disconnect();
      observers.clear();
    };
  }, []);

  return { cardHeights: heights, observeCard };
}