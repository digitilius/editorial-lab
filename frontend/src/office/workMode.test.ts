// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { demoArticleIdForOffice, effectiveWorkMode, isSoloMode } from "./workMode";
import type { Me } from "./workMode";

const me: Me = {
  id: "u1",
  username: "alice",
  memberships: [
    {
      id: "m1",
      role: "editor",
      active: true,
      office: { id: "o1", name: "Main", workMode: "SOLO", demoArticleId: "a-demo" },
    },
  ],
  defaultOffice: "o1",
};

describe("workMode helpers", () => {
  it("defaults to TEAM when workMode is missing", () => {
    const legacy: Me = {
      ...me,
      memberships: [{ ...me.memberships[0]!, office: { id: "o1", name: "Main" } }],
    };
    expect(effectiveWorkMode(legacy)).toBe("TEAM");
    expect(isSoloMode(legacy)).toBe(false);
  });

  it("detects SOLO and demo article id", () => {
    expect(effectiveWorkMode(me)).toBe("SOLO");
    expect(isSoloMode(me)).toBe(true);
    expect(demoArticleIdForOffice(me)).toBe("a-demo");
  });
});