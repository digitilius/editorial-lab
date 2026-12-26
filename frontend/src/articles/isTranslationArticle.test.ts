// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import type { components } from "../api/schema";
import { isTranslationArticle } from "./isTranslationArticle";

function article(
  overrides: Partial<components["schemas"]["Article"]> = {},
): components["schemas"]["Article"] {
  return {
    id: "00000000-0000-4000-8000-000000000135",
    office: { id: "office-1", name: "Редакция" },
    title: "Материал",
    state: "review",
    author: { membershipId: "m-1", fullName: "Автор" },
    workingDraftDirty: false,
    canEdit: true,
    ...overrides,
  };
}

describe("isTranslationArticle", () => {
  it("returns true when translationMode is set", () => {
    expect(isTranslationArticle(article({ translationMode: "full" }))).toBe(true);
    expect(isTranslationArticle(article({ translationMode: "summary" }))).toBe(true);
  });

  it("returns false when translationMode is absent", () => {
    expect(isTranslationArticle(article())).toBe(false);
  });
});