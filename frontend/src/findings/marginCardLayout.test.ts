// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import { fromDocument, getTextEditorExtensions } from "../editor";
import {
  firstValidAnchorFrom,
  partitionAnchoredMarginFindings,
  resolveMarginCardTops,
} from "./marginCardLayout";
import { FindingDecorations } from "./findingDecorations";
import { mockFindings, syntheticDocument } from "./mockFindings";
import { groupMarginFindings } from "./FindingMarginList";
import { seedTrackedAnchors } from "./liveAnchorTracking";
import { filterPrototypeFindings } from "./prototypeFindingsFilter";

function editorWithDoc(): Editor {
  const editor = new Editor({
    extensions: [
      ...getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
      FindingDecorations.configure({ findings: mockFindings }),
    ],
    content: fromDocument(syntheticDocument),
  });
  return editor;
}

describe("resolveMarginCardTops", () => {
  it("returns empty map for no items", () => {
    expect(resolveMarginCardTops([]).size).toBe(0);
  });

  it("keeps non-overlapping desired tops", () => {
    const tops = resolveMarginCardTops([
      { id: "a", desiredTop: 10, height: 20, sortKey: 0 },
      { id: "b", desiredTop: 40, height: 20, sortKey: 1 },
    ]);
    expect(tops.get("a")).toBe(10);
    expect(tops.get("b")).toBe(40);
  });

  it("pushes overlapping cards down with gap", () => {
    const tops = resolveMarginCardTops(
      [
        { id: "101", desiredTop: 10, height: 30, sortKey: 0 },
        { id: "102", desiredTop: 12, height: 20, sortKey: 1 },
      ],
      8,
    );
    expect(tops.get("101")).toBe(10);
    expect(tops.get("102")).toBe(48);
  });

  it("uses sortKey when desiredTop ties", () => {
    const tops = resolveMarginCardTops([
      { id: "second", desiredTop: 5, height: 10, sortKey: 1 },
      { id: "first", desiredTop: 5, height: 10, sortKey: 0 },
    ]);
    expect(tops.get("first")).toBe(5);
    expect(tops.get("second")).toBe(23);
  });
});

describe("firstValidAnchorFrom", () => {
  it("returns first valid block for multi-anchor finding", () => {
    const editor = editorWithDoc();
    try {
      const tracked = seedTrackedAnchors(mockFindings, editor.state.doc);
      const multi = mockFindings.find((f) => f.id.endsWith("104"))!;
      const from = firstValidAnchorFrom(multi, tracked);
      expect(from).not.toBeNull();
      const multiRows = tracked.filter((t) => t.findingId === multi.id).sort((a, b) => a.order - b.order);
      expect(from).toBe(multiRows.find((t) => t.live === "valid")!.from);
    } finally {
      editor.destroy();
    }
  });

  it("returns null when every anchor is unresolved", () => {
    const editor = editorWithDoc();
    try {
      const tracked = seedTrackedAnchors(mockFindings, editor.state.doc);
      const lost = mockFindings.find((f) => f.id.endsWith("106"))!;
      expect(firstValidAnchorFrom(lost, tracked)).toBeNull();
    } finally {
      editor.destroy();
    }
  });
});

describe("partitionAnchoredMarginFindings", () => {
  it("splits alignable and detached while preserving order", () => {
    const editor = editorWithDoc();
    try {
      const tracked = seedTrackedAnchors(mockFindings, editor.state.doc);
      const anchored = groupMarginFindings(filterPrototypeFindings(mockFindings, true)).anchored;
      const { alignable, detached } = partitionAnchoredMarginFindings(anchored, tracked);
      expect(alignable.map((f) => f.id.slice(-3))).toEqual(["101", "102", "103", "104", "105"]);
      expect(detached.map((f) => f.id.slice(-3))).toEqual(["106"]);
    } finally {
      editor.destroy();
    }
  });
});