// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor } from "@tiptap/core";
import { afterEach, describe, expect, it } from "vitest";

import { fromDocument, getTextEditorExtensions } from "../editor";
import {
  FindingDecorations,
  getFindingTrackedAnchors,
  getSelectedFindingId,
} from "./findingDecorations";
import {
  activateFindingInEditor,
  isFindingNavigable,
  primaryValidAnchorRange,
} from "./findingSelection";
import { mockFindings, syntheticDocument } from "./mockFindings";

const editors: Editor[] = [];
const bySuffix = (suffix: string) => mockFindings.find((finding) => finding.id.endsWith(suffix))!;

function createEditor(): Editor {
  const editor = new Editor({
    extensions: [
      ...getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
      FindingDecorations.configure({ findings: mockFindings }),
    ],
    content: fromDocument(syntheticDocument),
  });
  editors.push(editor);
  return editor;
}

afterEach(() => {
  for (const editor of editors.splice(0)) editor.destroy();
});

describe("findingSelection helpers", () => {
  it("treats document-scope and lost findings as non-navigable", () => {
    const editor = createEditor();
    const tracked = getFindingTrackedAnchors(editor.state);
    const documentScope = bySuffix("107");
    const lost = bySuffix("106");
    const anchored = bySuffix("102");
    expect(isFindingNavigable(documentScope, tracked)).toBe(false);
    expect(isFindingNavigable(lost, tracked)).toBe(false);
    expect(isFindingNavigable(anchored, tracked)).toBe(true);
  });

  it("returns the first valid anchor range by order", () => {
    const editor = createEditor();
    const tracked = getFindingTrackedAnchors(editor.state);
    const multi = bySuffix("104");
    const range = primaryValidAnchorRange(multi.id, tracked);
    expect(range).not.toBeNull();
    expect(range!.from).toBeLessThan(range!.to);
    expect(range!.point).toBe(false);
    const point = bySuffix("103");
    const pointRange = primaryValidAnchorRange(point.id, tracked);
    expect(pointRange?.point).toBe(true);
    expect(pointRange?.from).toBe(pointRange?.to);
  });

  it("activates a finding without changing the document or firing update", () => {
    const editor = createEditor();
    const tracked = getFindingTrackedAnchors(editor.state);
    const advisory = bySuffix("102");
    const before = editor.getJSON();
    let updates = 0;
    editor.on("update", () => updates++);
    activateFindingInEditor(editor, advisory.id, tracked);
    expect(getSelectedFindingId(editor.state)).toBe(advisory.id);
    expect(editor.state.selection.from).toBeGreaterThan(0);
    expect(editor.getJSON()).toEqual(before);
    expect(updates).toBe(0);
  });
});