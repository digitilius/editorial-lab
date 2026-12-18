// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only
import { Editor } from "@tiptap/core";
import { afterEach, describe, expect, it } from "vitest";
import { fromDocument, getTextEditorExtensions } from "../editor";
import {
  FINDING_SELECTION_META,
  findingDecorationsPluginKey,
  FindingDecorations,
  getFindingLivePresentation,
  getFindingTrackedAnchors,
  getSelectedFindingId,
} from "./findingDecorations";
import { mockFindings, syntheticDocument } from "./mockFindings";

const editors: Editor[] = [];
const bySuffix = (suffix: string) => mockFindings.find((finding) => finding.id.endsWith(suffix))!;
const mandatory = bySuffix("101");
const advisory = bySuffix("102");
const point = bySuffix("103");
const multi = bySuffix("104");
const lost = bySuffix("106");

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
type Deco = {
  from: number; to: number; spec: { findingId?: string };
  type: { attrs?: Record<string, string>; toDOM?: () => Node };
};
const cls = (deco: Deco) => deco.type.attrs?.class ?? "";
const decorations = (editor: Editor) =>
  findingDecorationsPluginKey.getState(editor.state)!.decorations.find() as unknown as Deco[];
const allFor = (editor: Editor, id: string) => decorations(editor).filter((deco) => deco.spec.findingId === id);
const live = (editor: Editor, id: string) => getFindingLivePresentation(editor.state).get(id);
function only(editor: Editor, id: string): Deco {
  const hits = allFor(editor, id);
  expect(hits).toHaveLength(1);
  return hits[0]!;
}
function click(editor: Editor, pos: number, target?: Element): boolean {
  const plugin = findingDecorationsPluginKey.get(editor.state)!;
  const event = { target: target ?? editor.view.dom } as unknown as MouseEvent;
  return plugin.props.handleClick!.call(plugin, editor.view, pos, event) === true;
}
function insertText(editor: Editor, pos: number, text: string) {
  editor.view.dispatch(editor.state.tr.insertText(text, pos));
}
function deleteRange(editor: Editor, from: number, to: number) {
  editor.view.dispatch(editor.state.tr.delete(from, to));
}
function deleteBlock(editor: Editor, blockId: string) {
  let range: { from: number; to: number } | undefined;
  editor.state.doc.descendants((node, pos) => {
    if (node.attrs.blockId === blockId && !range) range = { from: pos, to: pos + node.nodeSize };
  });
  if (!range) throw new Error(`Missing block ${blockId}`);
  editor.view.dispatch(editor.state.tr.delete(range.from, range.to));
}
afterEach(() => { for (const editor of editors.splice(0)) editor.destroy(); });

describe("finding decorations", () => {
  it("exposes tracked anchors from plugin state", () => {
    const editor = createEditor();
    const tracked = getFindingTrackedAnchors(editor.state);
    expect(tracked.length).toBeGreaterThan(0);
    expect(tracked.every((row) => typeof row.findingId === "string")).toBe(true);
  });

  it("decorates resolved inline anchors and skips unresolved ones", () => {
    const editor = createEditor();
    expect(decorations(editor)).toHaveLength(7);
    const hit = only(editor, mandatory.id);
    expect([hit.from, hit.to]).toEqual([8, 17]);
    expect(hit.type.attrs).toEqual({ class: "finding finding--typography finding--mandatory", "data-finding": mandatory.id });
    const unresolved = [bySuffix("106").id, bySuffix("107").id, bySuffix("108").id];
    expect(decorations(editor).some((deco) => unresolved.includes(deco.spec.findingId ?? ""))).toBe(false);
    expect(live(editor, lost.id)).toBe("valid");
  });
  it("renders point widgets without changing the document and selects them by position or fallback", () => {
    const editor = createEditor();
    const before = editor.getJSON();
    const hit = only(editor, point.id);
    expect(hit.from).toBe(hit.to);
    const span = hit.type.toDOM!() as HTMLElement;
    expect(span.className).toBe("finding finding--comment finding--advisory finding--point");
    expect(span.getAttribute("data-finding")).toBe(point.id);
    expect(editor.getJSON()).toEqual(before);
    expect(click(editor, hit.from)).toBe(false);
    expect(getSelectedFindingId(editor.state)).toBe(point.id);
    editor.commands.selectFinding(null);
    expect(click(editor, 0, span)).toBe(false);
    expect(getSelectedFindingId(editor.state)).toBe(point.id);
  });
  it("decorates every anchor of a multi-anchor finding with the same id", () => {
    const editor = createEditor();
    const hits = allFor(editor, multi.id);
    expect(hits.map((deco) => [deco.from, deco.to])).toEqual([[47, 53], [65, 76], [109, 116]]);
    expect(hits.every((deco) => deco.type.attrs?.["data-finding"] === multi.id &&
      cls(deco) === "finding finding--requirement finding--mandatory")).toBe(true);
  });
  it("prefers mandatory on overlap and keeps the click selection on repeated clicks", () => {
    const editor = createEditor();
    expect(click(editor, 15)).toBe(false);
    expect(getSelectedFindingId(editor.state)).toBe(mandatory.id);
    expect(cls(only(editor, mandatory.id))).toContain("finding--selected");
    expect(cls(only(editor, advisory.id))).not.toContain("finding--selected");
    expect(click(editor, 15)).toBe(false);
    expect(getSelectedFindingId(editor.state)).toBe(mandatory.id);
    editor.commands.selectFinding(null);
    expect(click(editor, 17)).toBe(false);
    expect(getSelectedFindingId(editor.state)).toBeNull();
  });
  it("applies selection command and meta without changing the document or firing update", () => {
    const editor = createEditor();
    const before = editor.getJSON();
    let updates = 0;
    editor.on("update", () => updates++);
    editor.commands.selectFinding(multi.id);
    expect(getSelectedFindingId(editor.state)).toBe(multi.id);
    expect(allFor(editor, multi.id).every((deco) => cls(deco).includes("finding--selected"))).toBe(true);
    expect(cls(only(editor, mandatory.id))).not.toContain("finding--selected");
    editor.commands.selectFinding(null);
    expect(getSelectedFindingId(editor.state)).toBeNull();
    expect(allFor(editor, multi.id).some((deco) => cls(deco).includes("finding--selected"))).toBe(false);
    editor.view.dispatch(editor.state.tr.setMeta(FINDING_SELECTION_META, mandatory.id));
    expect(getSelectedFindingId(editor.state)).toBe(mandatory.id);
    expect(editor.getJSON()).toEqual(before);
    expect(updates).toBe(0);
  });
  it("shifts highlights on insert before the quote and keeps boundary inserts outside the range", () => {
    const editor = createEditor();
    const before = only(editor, mandatory.id);
    insertText(editor, 1, "!");
    expect(only(editor, mandatory.id).from).toBe(before.from + 1);
    expect(live(editor, mandatory.id)).toBe("valid");

    const atStart = createEditor();
    insertText(atStart, only(atStart, mandatory.id).from, "?");
    expect(allFor(atStart, mandatory.id)).toHaveLength(1);
    expect(live(atStart, mandatory.id)).toBe("valid");

    const atEnd = createEditor();
    insertText(atEnd, only(atEnd, mandatory.id).to, ".");
    expect(allFor(atEnd, mandatory.id)).toHaveLength(1);
    expect(live(atEnd, mandatory.id)).toBe("valid");
  });
  it("marks a finding changed when text is inserted inside the quoted range", () => {
    const editor = createEditor();
    insertText(editor, 10, "X");
    expect(allFor(editor, mandatory.id)).toHaveLength(0);
    expect(live(editor, mandatory.id)).toBe("changed");
  });
  it("rebuilds decorations from the new document after doc-changing transactions", () => {
    const editor = createEditor();
    editor.commands.selectFinding(multi.id);
    const before = allFor(editor, multi.id).map((deco) => deco.from);
    editor.view.dispatch(editor.state.tr.insertText("!", 22));
    const after = allFor(editor, multi.id);
    expect(after.map((deco) => deco.from)).toEqual(before.map((from) => from + 1));
    expect(after.every((deco) => cls(deco).includes("finding--selected"))).toBe(true);
  });
  it("invalidates highlights on partial or full quote deletion and block removal", () => {
    const editor = createEditor();
    deleteRange(editor, 10, 11);
    expect(allFor(editor, mandatory.id)).toHaveLength(0);
    expect(live(editor, mandatory.id)).toBe("changed");

    const editor2 = createEditor();
    deleteRange(editor2, 8, 17);
    expect(allFor(editor2, mandatory.id)).toHaveLength(0);
    expect(live(editor2, mandatory.id)).toBe("changed");

    const editor3 = createEditor();
    deleteBlock(editor3, "b_para000001");
    expect(allFor(editor3, mandatory.id)).toHaveLength(0);
    expect(allFor(editor3, advisory.id)).toHaveLength(0);
    expect(allFor(editor3, point.id)).toHaveLength(0);
    expect(live(editor3, mandatory.id)).toBe("changed");
  });
  it("restores highlights after undo and invalidates again on redo", () => {
    const editor = createEditor();
    insertText(editor, 10, "X");
    expect(allFor(editor, mandatory.id)).toHaveLength(0);
    editor.commands.undo();
    expect(allFor(editor, mandatory.id)).toHaveLength(1);
    expect(live(editor, mandatory.id)).toBe("valid");
    editor.commands.redo();
    expect(allFor(editor, mandatory.id)).toHaveLength(0);
    expect(live(editor, mandatory.id)).toBe("changed");
  });
  it("reports partial live presentation when only some multi-anchor fragments change", () => {
    const editor = createEditor();
    insertText(editor, 66, "!");
    expect(allFor(editor, multi.id)).toHaveLength(2);
    expect(live(editor, multi.id)).toBe("partial");
  });
  it("reports changed when every anchor of a multi-anchor finding is invalidated", () => {
    const editor = createEditor();
    const spans = allFor(editor, multi.id).map((deco) => [deco.from, deco.to] as const).sort((a, b) => b[0] - a[0]);
    for (const [from, to] of spans) deleteRange(editor, from, to);
    expect(allFor(editor, multi.id)).toHaveLength(0);
    expect(live(editor, multi.id)).toBe("changed");
  });
  it("marks anchors changed after a split (duplicate blockId) and restores them on undo", () => {
    const editor = createEditor();
    editor.view.dispatch(editor.state.tr.split(10));
    expect(allFor(editor, mandatory.id)).toHaveLength(0);
    expect(live(editor, mandatory.id)).toBe("changed");
    editor.commands.undo();
    expect(allFor(editor, mandatory.id)).toHaveLength(1);
    expect(live(editor, mandatory.id)).toBe("valid");
  });
  it("reports partial change when a merge removes one block of a multi-block finding", () => {
    const editor = createEditor();
    let outer: { pos: number; size: number } | undefined;
    let nested: { pos: number; size: number } | undefined;
    editor.state.doc.descendants((node, pos) => {
      if (node.attrs.blockId === "b_para000002") outer = { pos, size: node.nodeSize };
      if (node.attrs.blockId === "b_para000003") nested = { pos, size: node.nodeSize };
    });
    editor.view.dispatch(editor.state.tr.delete(outer!.pos + outer!.size - 1, nested!.pos + 1));
    expect(allFor(editor, multi.id)).toHaveLength(2);
    expect(live(editor, multi.id)).toBe("partial");
    editor.commands.undo();
    expect(allFor(editor, multi.id)).toHaveLength(3);
    expect(live(editor, multi.id)).toBe("valid");
  });
  it("redraws a selected point widget with the selected class", () => {
    const editor = createEditor();
    const widget = () => editor.view.dom.querySelector('[data-finding="' + point.id + '"]');
    expect(widget()?.className).not.toContain("finding--selected");
    editor.commands.selectFinding(point.id);
    expect(widget()?.className).toContain("finding--selected");
    editor.commands.selectFinding(null);
    expect(widget()?.className).not.toContain("finding--selected");
  });

  it("setFindings command updates decorations without remounting editor", () => {
    const editor = createEditor();
    expect(decorations(editor)).toHaveLength(7);
    editor.commands.selectFinding(mandatory.id);
    expect(getSelectedFindingId(editor.state)).toBe(mandatory.id);

    const openOnly = mockFindings.filter((finding) => finding.status === "open");
    editor.commands.setFindings(openOnly);
    expect(decorations(editor).length).toBeLessThan(7);
    expect(getSelectedFindingId(editor.state)).toBe(mandatory.id);
    expect(allFor(editor, mandatory.id)).toHaveLength(1);

    editor.commands.setFindings([]);
    expect(decorations(editor)).toHaveLength(0);
    expect(getSelectedFindingId(editor.state)).toBeNull();

    insertText(editor, 10, "Y");
    editor.commands.undo();
    expect(editor.getJSON()).toEqual(fromDocument(syntheticDocument));

    editor.commands.setFindings(mockFindings);
    expect(decorations(editor)).toHaveLength(7);
    insertText(editor, 10, "Z");
    editor.commands.undo();
    expect(editor.getJSON()).toEqual(fromDocument(syntheticDocument));
  });
});
