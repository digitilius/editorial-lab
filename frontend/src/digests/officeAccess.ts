// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

export type Me = components["schemas"]["Me"];

export function isEditorInOffice(me: Me | undefined, officeId: string): boolean {
  return (me?.memberships ?? []).some(
    (membership) =>
      membership.office.id === officeId && membership.role === "editor" && membership.active !== false,
  );
}

/** First office id from active memberships (stable list order). */
export function firstActiveOfficeId(me: Me | undefined): string | undefined {
  for (const membership of me?.memberships ?? []) {
    if (membership.active === false) continue;
    return membership.office.id;
  }
  return undefined;
}

export function hasActiveMembershipInOffice(me: Me | undefined, officeId: string): boolean {
  return (me?.memberships ?? []).some(
    (membership) => membership.office.id === officeId && membership.active !== false,
  );
}