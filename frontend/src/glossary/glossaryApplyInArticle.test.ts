// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import { describe, expect, it } from "vitest";

import type { Finding } from "../findings/findingsApi";
import type { TrackedAnchor } from "../findings/liveAnchorTracking";
import { planGlossaryApplyInArticle } from "./glossaryApplyInArticle";

function finding(overrides: Partial<Finding> = {}): Finding {
  return {
    id: "f1",
    articleId: "a1",
    severity: "medium",
    status: "open",
    kind: "glossary",
    message: "msg",
    anchors: [
      {
        versionId: "v1",
        blockId: "b1",
        start: 0,
        end: 3,
        quote: "foo",
        status: "exact",
      },
    ],
    glossaryEntryId: "e1",
    autoFix: false,
    ...overrides,
  } as Finding;
}

const baseFinding = finding();
const tracked: TrackedAnchor[] = [
  {
    findingId: baseFinding.id,
    from: 1,
    to: 4,
    live: "valid",
    point: false,
    order: 0,
    severity: baseFinding.severity,
    anchor: baseFinding.anchors[0]!,
  },
];

describe("planGlossaryApplyInArticle", () => {
  it("returns empty without editor", () => {
    expect(planGlossaryApplyInArticle(null, "e1", "вариант", [finding()], tracked)).toEqual([]);
  });

  it("plans replacement for matching open finding", () => {
    const editor = {
      isEditable: true,
      state: { doc: { textBetween: () => "foo", content: { size: 10 } } },
    } as unknown as Editor;
    const candidates = planGlossaryApplyInArticle(editor, "e1", "вариант", [finding()], tracked);
    expect(candidates).toHaveLength(1);
    expect(candidates[0]!.replace).toBe("вариант");
  });
});