// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import {
  ACTION_TYPES,
  ARTICLE_STATES,
  actionTypeLabel,
  articleStateColor,
  articleStateLabel,
} from "./labels";

describe("labels", () => {
  it("has a label and color for every article state", () => {
    for (const state of ARTICLE_STATES) {
      expect(articleStateLabel[state]).toEqual(expect.any(String));
      expect(articleStateLabel[state].length).toBeGreaterThan(0);
      expect(articleStateColor[state]).toEqual(expect.any(String));
    }
  });

  it("has a label for every action type", () => {
    for (const type of ACTION_TYPES) {
      expect(actionTypeLabel[type]).toEqual(expect.any(String));
      expect(actionTypeLabel[type].length).toBeGreaterThan(0);
    }
  });

  it("covers the full enum sets", () => {
    expect(Object.keys(articleStateLabel).sort()).toEqual([...ARTICLE_STATES].sort());
    expect(Object.keys(actionTypeLabel).sort()).toEqual([...ACTION_TYPES].sort());
  });
});
