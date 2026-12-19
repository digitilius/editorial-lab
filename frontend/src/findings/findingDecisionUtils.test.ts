// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { canRememberForArticle, canRememberInOffice } from "./findingDecisionUtils";
import type { Me } from "./findingDecisionUtils";

const officeId = "office-1";
const authorMembershipId = "00000000-0000-4000-8000-000000000902";

function article(
  overrides: Partial<{
    state: "draft" | "review" | "assignment";
    authorMembershipId: string;
    officeId: string;
  }> = {},
) {
  return {
    office: { id: overrides.officeId ?? officeId, name: "Тест" },
    state: overrides.state ?? "draft",
    author: { membershipId: overrides.authorMembershipId ?? authorMembershipId, fullName: "Автор" },
  };
}

function me(memberships: Me["memberships"]): Me {
  return {
    id: "user-1",
    username: "test",
    memberships,
  };
}

describe("canRememberForArticle", () => {
  it("allows active editor in the office", () => {
    const editorMe = me([
      {
        id: "m-editor",
        office: { id: officeId, name: "Тест" },
        role: "editor",
        active: true,
      },
    ]);
    expect(canRememberInOffice(editorMe, officeId)).toBe(true);
    expect(canRememberForArticle(editorMe, article())).toBe(true);
  });

  it("allows article author in draft when membership matches", () => {
    const authorMe = me([
      {
        id: authorMembershipId,
        office: { id: officeId, name: "Тест" },
        role: "author",
        active: true,
      },
    ]);
    expect(canRememberForArticle(authorMe, article())).toBe(true);
  });

  it("denies author when article is not draft", () => {
    const authorMe = me([
      {
        id: authorMembershipId,
        office: { id: officeId, name: "Тест" },
        role: "author",
        active: true,
      },
    ]);
    expect(canRememberForArticle(authorMe, article({ state: "review" }))).toBe(false);
  });

  it("denies non-author member in draft", () => {
    const otherMe = me([
      {
        id: "00000000-0000-4000-8000-000000000999",
        office: { id: officeId, name: "Тест" },
        role: "author",
        active: true,
      },
    ]);
    expect(canRememberForArticle(otherMe, article())).toBe(false);
  });

  it("denies inactive membership even when ids match", () => {
    const inactiveMe = me([
      {
        id: authorMembershipId,
        office: { id: officeId, name: "Тест" },
        role: "author",
        active: false,
      },
    ]);
    expect(canRememberForArticle(inactiveMe, article())).toBe(false);
  });

  it("prefers editor when user is both editor and article author", () => {
    const dualMe = me([
      {
        id: authorMembershipId,
        office: { id: officeId, name: "Тест" },
        role: "editor",
        active: true,
      },
    ]);
    expect(canRememberForArticle(dualMe, article({ authorMembershipId }))).toBe(true);
    expect(canRememberInOffice(dualMe, officeId)).toBe(true);
  });
});