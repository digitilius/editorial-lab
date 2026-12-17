// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { JSONContent } from "@tiptap/core";
import { describe, expect, it } from "vitest";
import { BLOCK_ID_PATTERN, fromDocument } from "../editor";
import { mockFindings, mockFindingsSource, SYNTHETIC_ARTICLE_ID, SYNTHETIC_VERSION_ID, syntheticDocument } from "./mockFindings";

const editorDocument = fromDocument(syntheticDocument);
const textBlockTypes = new Set(["paragraph", "heading", "codeBlock", "figcaption"]);
type TextBlock = { blockId: string; text: string };
const inlineText = (node: JSONContent): string => (node.content ?? []).map((child) => child.type === "text" ? child.text ?? "" : child.type === "hardBreak" ? "\n" : "").join("");

function anchorBlocks(root: JSONContent): TextBlock[] {
  const result: TextBlock[] = [];
  function visit(node: JSONContent): void {
    if (textBlockTypes.has(node.type ?? "")) result.push({ blockId: String(node.attrs?.blockId), text: inlineText(node) });
    node.content?.forEach(visit);
  }
  visit(root);
  return result;
}
const allBlockIds = (node: JSONContent): string[] => [...(typeof node.attrs?.blockId === "string" ? [node.attrs.blockId] : []), ...(node.content ?? []).flatMap(allBlockIds)];

const blocks = anchorBlocks(editorDocument);
const texts = new Map(blocks.map((block) => [block.blockId, block.text]));
function textOf(blockId: string): string {
  const text = texts.get(blockId);
  if (text === undefined) throw new Error(`Missing block ${blockId}`);
  return text;
}

describe("synthetic document", () => {
  it("stays valid and preserves split marks, hardBreak, nested lists, and figure", () => {
    expect(editorDocument.type).toBe("doc");
    expect(editorDocument.content?.[0]?.content).toEqual([
      { type: "text", text: "Prefix " },
      { type: "text", text: "marked", marks: [{ type: "bold" }] },
      { type: "text", text: " " },
      { type: "text", text: "😀", marks: [{ type: "italic" }] },
      { type: "hardBreak" }, { type: "text", text: "tail" },
    ]);
    expect(editorDocument.content?.[1]).toMatchObject({ type: "bulletList", content: [{ type: "listItem", content: [{ type: "paragraph" }, { type: "bulletList", content: [{ type: "listItem", content: [{ type: "paragraph", attrs: { blockId: "b_para000003" } }] }] }] }] });
    expect(editorDocument.content?.at(-1)).toMatchObject({ type: "figure", content: [{ type: "image", attrs: { mediaId: "00000000-0000-4000-8000-000000000001" } }, { type: "figcaption", attrs: { blockId: "b_cap0000001" } }] });
    const ids = allBlockIds(editorDocument);
    expect(ids).toHaveLength(10);
    expect(new Set(ids).size).toBe(10);
    ids.forEach((id) => expect(id).toMatch(BLOCK_ID_PATTERN));
  });

  it("has the expected independent canonical text blocks only", () => {
    expect(blocks).toEqual([
      { blockId: "b_para000001", text: "Prefix marked 😀\ntail" },
      { blockId: "b_para000002", text: "Outer item" },
      { blockId: "b_para000003", text: "Nested target" },
      { blockId: "b_code000001", text: "const answer = 42;\nconsole.log(answer);" },
      { blockId: "b_cap0000001", text: "Figure caption" },
    ]);
  });
});

describe("mock findings", () => {
  it("uses valid UUIDs and correct anchor slices and context", () => {
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
    [SYNTHETIC_ARTICLE_ID, SYNTHETIC_VERSION_ID, ...mockFindings.map((finding) => finding.id)].forEach((id) => expect(id).toMatch(uuid));
    for (const finding of mockFindings) for (const anchor of finding.anchors) {
      expect(anchor.blockId).toMatch(BLOCK_ID_PATTERN);
      expect(anchor.versionId).toBe(SYNTHETIC_VERSION_ID);
      const text = texts.get(anchor.blockId);
      if (anchor.status === "lost") { expect(text).toBeUndefined(); continue; }
      if (text === undefined) throw new Error(`Missing anchor block ${anchor.blockId}`);
      expect(Number.isInteger(anchor.start) && Number.isInteger(anchor.end)).toBe(true);
      expect(anchor.start >= 0 && anchor.end >= anchor.start && anchor.end <= text.length).toBe(true);
      expect(anchor.quote).toBe(text.slice(anchor.start, anchor.end));
      expect(anchor.prefix).toBe(text.slice(Math.max(0, anchor.start - 32), anchor.start));
      expect(anchor.suffix).toBe(text.slice(anchor.end, anchor.end + 32));
      expect((anchor.prefix?.length ?? 33) <= 32 && (anchor.suffix?.length ?? 33) <= 32).toBe(true);
    }
  });

  it("uses explicit UTF-16 offsets for emoji, newline, overlap, and point anchors", () => {
    const main = textOf("b_para000001");
    expect([main, main.length, "😀".length, main.slice(14, 16), main[16], main.slice(17)]).toEqual([
      "Prefix marked 😀\ntail", 21, 2, "😀", "\n", "tail",
    ]);
    expect(mockFindings[0]?.anchors[0]).toMatchObject({ start: 7, end: 16, quote: "marked 😀", prefix: "Prefix ", suffix: "\ntail" });
    expect(mockFindings[1]?.anchors[0]).toMatchObject({ start: 14, end: 16, quote: "😀", prefix: "Prefix marked ", suffix: "\ntail" });
    expect(mockFindings[2]).toMatchObject({ status: "open", anchors: [{ start: 21, end: 21, quote: "", prefix: "Prefix marked 😀\ntail", suffix: "" }] });
  });

  it("covers ordering, overlap, statuses, and document-level cases", () => {
    for (const finding of mockFindings.filter((item) => item.anchors.length > 1)) {
      const indices = finding.anchors.map((anchor) => blocks.findIndex((block) => block.blockId === anchor.blockId));
      expect(indices.every((index, i) => i === 0 || index > indices[i - 1]!)).toBe(true);
    }
    expect(mockFindings[3]?.anchors.map((anchor) => blocks.findIndex((block) => block.blockId === anchor.blockId))).toEqual([2, 3, 4]);
    expect([mockFindings[0]?.severity, mockFindings[1]?.severity]).toEqual(["mandatory", "advisory"]);
    expect(mockFindings[0]!.anchors[0]!.start < mockFindings[1]!.anchors[0]!.end && mockFindings[1]!.anchors[0]!.start < mockFindings[0]!.anchors[0]!.end).toBe(true);
    expect(mockFindings[4]?.anchors[0]?.status).toBe("relocated");
    expect(mockFindings[5]).toMatchObject({ status: "outdated", anchors: [{ status: "lost" }] });
    expect(mockFindings[6]).toMatchObject({ anchors: [], placeNotFound: false });
    expect(mockFindings[7]).toMatchObject({ status: "accepted", anchors: [], placeNotFound: true });
    expect(new Set(mockFindings.map((finding) => finding.status))).toEqual(new Set(["open", "inProgress", "accepted", "rejected", "withdrawn", "outdated"]));
    expect(new Set(mockFindings.flatMap((finding) => finding.anchors.map((anchor) => anchor.status)))).toEqual(new Set(["exact", "relocated", "lost"]));
    mockFindings.forEach((finding) => { expect(finding.title).toMatch(/[А-Яа-яЁё]/); expect(finding.explanation).toMatch(/[А-Яа-яЁё]/); });
  });
});

describe("mockFindingsSource", () => {
  it("filters conjunctively and is isolated from other articles and versions", async () => {
    const all = await mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID);
    expect(all).toHaveLength(8);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { version: SYNTHETIC_VERSION_ID })).resolves.toEqual(all);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { type: "typography" })).resolves.toEqual([mockFindings[0]]);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { severity: "mandatory" })).resolves.toEqual([mockFindings[0], mockFindings[3]]);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { status: "open" })).resolves.toEqual([mockFindings[0], mockFindings[2], mockFindings[6]]);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { type: "typography", severity: "mandatory", status: "open" })).resolves.toEqual([mockFindings[0]]);
    await expect(mockFindingsSource.listFindings("00000000-0000-4000-8000-000000000999")).resolves.toEqual([]);
    await expect(mockFindingsSource.listFindings(SYNTHETIC_ARTICLE_ID, { version: "00000000-0000-4000-8000-000000000999" })).resolves.toEqual([]);
  });
});
