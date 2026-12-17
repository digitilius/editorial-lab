// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { getSchema, type JSONContent } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { describe, expect, it } from "vitest";
import { fromDocument, getTextEditorExtensions } from "../editor";
import {
  buildAnchorIndex,
  resolveAnchor,
  resolveAnchorInDocument,
  type AnchorResolution,
} from "./anchorPositions";
import type { Anchor } from "./findingsSource";
import { SYNTHETIC_VERSION_ID, syntheticDocument } from "./mockFindings";

const editorJson = fromDocument(syntheticDocument);
const pmDoc = getSchema(getTextEditorExtensions()).nodeFromJSON(editorJson);
const index = buildAnchorIndex(editorJson);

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

function anchor(
  blockId: string,
  start: number,
  end: number,
  quote: string,
  status: Anchor["status"] = "exact",
): Anchor {
  return { versionId: SYNTHETIC_VERSION_ID, blockId, start, end, quote, status };
}

function unresolved(resolution: AnchorResolution): string | undefined {
  return resolution.status === "unresolved" ? resolution.reason : undefined;
}

describe("anchor positions", () => {
  it("resolves marks, emoji, hardBreak, and point boundaries independently of PM offsets", () => {
    const blockId = "b_para000001";
    const cases: [number, number, string, boolean][] = [
      [7, 16, "marked 😀", false],
      [14, 16, "😀", false],
      [16, 17, "\n", false],
      [21, 21, "", true],
      [0, 0, "", true],
    ];
    for (const [start, end, quote, point] of cases) {
      expect(resolveAnchor(index, anchor(blockId, start, end, quote))).toEqual({
        status: "resolved",
        from: position(blockId, start),
        to: position(blockId, end),
        point,
      });
    }
    expect(cases.map(([start, end]) => [position(blockId, start), position(blockId, end)])).toEqual([
      [8, 17],
      [15, 17],
      [17, 18],
      [22, 22],
      [1, 1],
    ]);
  });

  it("resolves nested lists, code block, figcaption, and relocated anchors", () => {
    const cases: [string, number, number, string, Anchor["status"]][] = [
      ["b_para000002", 6, 10, "item", "relocated"],
      ["b_para000003", 7, 13, "target", "exact"],
      ["b_code000001", 6, 17, "answer = 42", "exact"],
      ["b_cap0000001", 7, 14, "caption", "exact"],
    ];
    for (const [blockId, start, end, quote, status] of cases) {
      expect(resolveAnchor(index, anchor(blockId, start, end, quote, status))).toEqual({
        status: "resolved",
        from: position(blockId, start),
        to: position(blockId, end),
        point: false,
      });
    }
    expect(cases.map(([blockId, start, end]) => [position(blockId, start), position(blockId, end)])).toEqual([
      [32, 36],
      [47, 53],
      [65, 76],
      [109, 116],
    ]);
  });

  it("reports unresolved reasons and delegates through the document wrapper", () => {
    const blockId = "b_para000001";
    expect(unresolved(resolveAnchor(index, anchor(blockId, 0, 0, "", "lost")))).toBe("lost");
    expect(unresolved(resolveAnchor(index, anchor("b_missing001", 0, 0, "")))).toBe("missingBlock");
    expect(unresolved(resolveAnchor(index, anchor("b_list000001", 0, 0, "")))).toBe("notTextBlock");
    expect(unresolved(resolveAnchor(index, anchor(blockId, -1, 1, "")))).toBe("invalidRange");
    expect(unresolved(resolveAnchor(index, anchor(blockId, 0, 22, "")))).toBe("invalidRange");
    expect(unresolved(resolveAnchor(index, anchor(blockId, 5, 4, "")))).toBe("invalidRange");
    expect(unresolved(resolveAnchor(index, anchor(blockId, 0.5, 1, "")))).toBe("invalidRange");
    expect(unresolved(resolveAnchor(index, anchor(blockId, 0, 3, "Nope")))).toBe("quoteMismatch");
    expect(resolveAnchorInDocument(editorJson, anchor(blockId, 7, 16, "marked 😀"))).toEqual({
      status: "resolved",
      from: position(blockId, 7),
      to: position(blockId, 16),
      point: false,
    });

    const duplicate: JSONContent = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        { type: "paragraph", attrs: { blockId: "b_dup0000001" }, content: [{ type: "text", text: "dup" }] },
        { type: "paragraph", attrs: { blockId: "b_dup0000001" }, content: [{ type: "text", text: "dup" }] },
      ],
    };
    expect(unresolved(resolveAnchor(buildAnchorIndex(fromDocument(duplicate)), anchor("b_dup0000001", 0, 3, "dup")))).toBe(
      "ambiguousBlock",
    );
  });
});
