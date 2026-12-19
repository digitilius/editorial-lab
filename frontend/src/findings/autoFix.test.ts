// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Editor, getSchema, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { afterEach, describe, expect, it } from "vitest";

import { fromDocument, getTextEditorExtensions } from "../editor";
import {
  applyBatchAutoFixes,
  applySingleAutoFix,
  planBatchAutoFixes,
  resolveAutoFixCandidate,
  type AutoFixCandidate,
} from "./autoFix";
import type { Finding } from "./findingsApi";
import { seedTrackedAnchors } from "./liveAnchorTracking";
import type { TrackedAnchor } from "./liveAnchorTracking";

const BLOCK_ID = "b_aaaaaaaa01";
const PARAGRAPH_TEXT = "Первый абзац черновика";
const VERSION_ID = "00000000-0000-4000-8000-0000000000a2";

const paragraphDoc: JSONContent = {
  type: "doc",
  attrs: { schemaVersion: 1 },
  content: [
    {
      type: "paragraph",
      attrs: { blockId: BLOCK_ID },
      content: [{ type: "text", text: PARAGRAPH_TEXT }],
    },
  ],
};

const editors: Editor[] = [];

const pmDoc = getSchema(getTextEditorExtensions()).nodeFromJSON(fromDocument(paragraphDoc));

function findBlock(blockId: string): { pos: number; node: ProseMirrorNode } {
  let result: { pos: number; node: ProseMirrorNode } | undefined;
  pmDoc.descendants((node, pos) => {
    if (node.attrs.blockId === blockId) result = { pos, node };
  });
  if (!result) throw new Error(`Missing block ${blockId}`);
  return result;
}

function position(blockId: string, offset: number): number {
  return findBlock(blockId).pos + 1 + offset;
}

function createEditor(editable = true): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content: fromDocument(paragraphDoc),
    editable,
  });
  editors.push(editor);
  return editor;
}

function baseFinding(overrides: Partial<Finding> = {}): Finding {
  return {
    id: "00000000-0000-4000-8000-000000000201",
    type: "typography",
    severity: "mandatory",
    status: "open",
    title: "Тест",
    explanation: "Пояснение",
    autoFix: true,
    suggestion: { replace: "параграф" },
    anchors: [
      {
        versionId: VERSION_ID,
        blockId: BLOCK_ID,
        start: 7,
        end: 13,
        quote: PARAGRAPH_TEXT.slice(7, 13),
        status: "exact",
      },
    ],
    ...overrides,
  };
}

function trackedRow(finding: Finding, from: number, to: number, live: TrackedAnchor["live"] = "valid"): TrackedAnchor {
  return {
    findingId: finding.id,
    order: 0,
    severity: finding.severity,
    anchor: finding.anchors[0]!,
    from,
    to,
    point: false,
    live,
  };
}

afterEach(() => {
  for (const editor of editors.splice(0)) editor.destroy();
});

describe("resolveAutoFixCandidate", () => {
  it("returns a candidate for an exact open finding with a valid tracked row", () => {
    const finding = baseFinding();
    const from = position(BLOCK_ID, 7);
    const to = position(BLOCK_ID, 13);
    const candidate = resolveAutoFixCandidate(finding, [trackedRow(finding, from, to)]);
    expect(candidate).toMatchObject({
      from,
      to,
      replace: "параграф",
      relocated: false,
    });
  });

  it("accepts inProgress findings and marks relocated anchors", () => {
    const finding = baseFinding({
      status: "inProgress",
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 7,
          end: 13,
          quote: PARAGRAPH_TEXT.slice(7, 13),
          status: "relocated",
        },
      ],
    });
    const from = position(BLOCK_ID, 7);
    const to = position(BLOCK_ID, 13);
    const candidate = resolveAutoFixCandidate(finding, [trackedRow(finding, from, to)]);
    expect(candidate?.relocated).toBe(true);
  });

  it("returns null for multi-anchor, point, changed, closed, or disabled auto-fix findings", () => {
    const from = position(BLOCK_ID, 7);
    const to = position(BLOCK_ID, 13);
    const multi = baseFinding({
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 0,
          end: 5,
          quote: "Первы",
          status: "exact",
        },
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 7,
          end: 13,
          quote: "абзац",
          status: "exact",
        },
      ],
    });
    expect(resolveAutoFixCandidate(multi, [])).toBeNull();

    const pointFinding = baseFinding({
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 7,
          end: 7,
          quote: "",
          status: "exact",
        },
      ],
    });
    expect(
      resolveAutoFixCandidate(pointFinding, [
        { ...trackedRow(pointFinding, from, from), point: true },
      ]),
    ).toBeNull();

    const changed = baseFinding();
    expect(resolveAutoFixCandidate(changed, [trackedRow(changed, from, to, "changed")])).toBeNull();

    expect(resolveAutoFixCandidate(baseFinding({ status: "accepted" }), [trackedRow(baseFinding(), from, to)])).toBeNull();
    expect(resolveAutoFixCandidate(baseFinding({ autoFix: false }), [trackedRow(baseFinding(), from, to)])).toBeNull();
    expect(resolveAutoFixCandidate(baseFinding({ suggestion: undefined }), [trackedRow(baseFinding(), from, to)])).toBeNull();
  });
});

describe("applySingleAutoFix", () => {
  it("replaces document text and deletes with an empty replacement", () => {
    const editor = createEditor();
    const finding = baseFinding({ suggestion: { replace: "параграф" } });
    const from = position(BLOCK_ID, 7);
    const to = position(BLOCK_ID, 13);
    const candidate = resolveAutoFixCandidate(finding, [trackedRow(finding, from, to)])!;

    expect(applySingleAutoFix(editor, candidate)).toBe(true);
    expect(editor.state.doc.textBetween(from, from + "параграф".length)).toBe("параграф");

    const deleteFinding = baseFinding({ id: "00000000-0000-4000-8000-000000000202", suggestion: { replace: "" } });
    const deleteCandidate: AutoFixCandidate = {
      finding: deleteFinding,
      from: position(BLOCK_ID, 6),
      to: position(BLOCK_ID, 7),
      replace: "",
      relocated: false,
    };
    expect(applySingleAutoFix(editor, deleteCandidate)).toBe(true);
    expect(editor.getText()).not.toContain("  ");
  });

  it("refuses out-of-bounds ranges and non-editable editors", () => {
    const editor = createEditor(false);
    const finding = baseFinding();
    const candidate: AutoFixCandidate = {
      finding,
      from: 1,
      to: 2,
      replace: "x",
      relocated: false,
    };
    expect(applySingleAutoFix(editor, candidate)).toBe(false);
    editor.setEditable(true);
    expect(applySingleAutoFix(editor, { ...candidate, from: 9999, to: 10000 })).toBe(false);
  });
});

describe("planBatchAutoFixes", () => {
  it("keeps non-overlapping fixes in descending order and counts overlap skips", () => {
    const first = baseFinding({ id: "f-1", suggestion: { replace: "1" } });
    const second = baseFinding({
      id: "f-2",
      suggestion: { replace: "2" },
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 13,
          end: 22,
          quote: PARAGRAPH_TEXT.slice(13, 22),
          status: "exact",
        },
      ],
    });
    const overlap = baseFinding({
      id: "f-3",
      suggestion: { replace: "3" },
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 10,
          end: 16,
          quote: PARAGRAPH_TEXT.slice(10, 16),
          status: "exact",
        },
      ],
    });

    const tracked = [
      trackedRow(first, position(BLOCK_ID, 7), position(BLOCK_ID, 13)),
      trackedRow(second, position(BLOCK_ID, 13), position(BLOCK_ID, 22)),
      trackedRow(overlap, position(BLOCK_ID, 10), position(BLOCK_ID, 16)),
    ];

    const plan = planBatchAutoFixes([first, second, overlap], tracked);
    expect(plan.applicable.map((entry) => entry.finding.id)).toEqual(["f-2", "f-1"]);
    expect(plan.skippedOverlap).toBe(1);
    expect(plan.skippedRelocated).toBe(0);
  });

  it("counts relocated and unavailable findings", () => {
    const relocated = baseFinding({
      id: "rel",
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 7,
          end: 13,
          quote: PARAGRAPH_TEXT.slice(7, 13),
          status: "relocated",
        },
      ],
    });
    const lost = baseFinding({ id: "lost" });
    const plan = planBatchAutoFixes(
      [relocated, lost],
      [trackedRow(lost, position(BLOCK_ID, 7), position(BLOCK_ID, 13), "unresolved")],
    );
    expect(plan.applicable).toHaveLength(0);
    expect(plan.skippedRelocated).toBe(1);
    expect(plan.skippedUnavailable).toBe(1);
  });
});

describe("applyBatchAutoFixes", () => {
  it("applies multiple edits in one undo step even if callers pass ascending ranges", () => {
    const editor = createEditor();
    const findings = [
      baseFinding({ id: "f-1", suggestion: { replace: "I" } }),
      baseFinding({
        id: "f-2",
        suggestion: { replace: "лист" },
        anchors: [
          {
            versionId: VERSION_ID,
            blockId: BLOCK_ID,
            start: 13,
            end: 22,
            quote: PARAGRAPH_TEXT.slice(13, 22),
            status: "exact",
          },
        ],
      }),
    ];
    const tracked = seedTrackedAnchors(findings, editor.state.doc);
    const plan = planBatchAutoFixes(findings, tracked);
    const ascending = [...plan.applicable].sort((left, right) => left.from - right.from);

    const applied = applyBatchAutoFixes(editor, ascending);
    expect(applied).toEqual(["f-2", "f-1"]);
    expect(editor.getText()).toContain("лист");
    editor.commands.undo();
    expect(editor.getText()).toBe(PARAGRAPH_TEXT);
  });
});