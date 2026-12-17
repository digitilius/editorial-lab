// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only
import { Editor } from "@tiptap/core";
import { afterEach, describe, expect, it } from "vitest";
import { fromDocument, getTextEditorExtensions } from "../editor";
import { FINDING_SELECTION_META, findingDecorationsPluginKey, FindingDecorations, getSelectedFindingId } from "./findingDecorations";
import { mockFindings, syntheticDocument } from "./mockFindings";

const editors: Editor[] = [];
const bySuffix = (suffix: string) => mockFindings.find((finding) => finding.id.endsWith(suffix))!;
const mandatory = bySuffix("101");
const advisory = bySuffix("102");
const point = bySuffix("103");
const multi = bySuffix("104");
function createEditor(): Editor {
  const editor = new Editor({
    extensions: [...getTextEditorExtensions({ uniqueBlockId: false }), FindingDecorations.configure({ findings: mockFindings })],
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
afterEach(() => { for (const editor of editors.splice(0)) editor.destroy(); });

describe("finding decorations", () => {
  it("decorates resolved inline anchors and skips unresolved ones", () => {
    const editor = createEditor();
    expect(decorations(editor)).toHaveLength(7);
    const hit = only(editor, mandatory.id);
    expect([hit.from, hit.to]).toEqual([8, 17]);
    expect(hit.type.attrs).toEqual({ class: "finding finding--typography finding--mandatory", "data-finding": mandatory.id });
    const unresolved = [bySuffix("106").id, bySuffix("107").id, bySuffix("108").id];
    expect(decorations(editor).some((deco) => unresolved.includes(deco.spec.findingId ?? ""))).toBe(false);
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
  it("rebuilds decorations from the new document after doc-changing transactions", () => {
    const editor = createEditor();
    editor.commands.selectFinding(multi.id);
    const before = allFor(editor, multi.id).map((deco) => deco.from);
    editor.view.dispatch(editor.state.tr.insertText("!", 22));
    const after = allFor(editor, multi.id);
    expect(after.map((deco) => deco.from)).toEqual(before.map((from) => from + 1));
    expect(after.every((deco) => cls(deco).includes("finding--selected"))).toBe(true);
  });
});
