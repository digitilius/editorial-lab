// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

export type Me = components["schemas"]["Me"];
export type WorkMode = components["schemas"]["WorkMode"];

export function resolveOfficeId(me: Me | undefined, officeId?: string): string | undefined {
  if (officeId) {
    return officeId;
  }
  if (me?.defaultOffice) {
    const hasDefault = (me.memberships ?? []).some(
      (m) => m.active !== false && m.office.id === me.defaultOffice,
    );
    if (hasDefault) {
      return me.defaultOffice;
    }
  }
  for (const membership of me?.memberships ?? []) {
    if (membership.active !== false) {
      return membership.office.id;
    }
  }
  return undefined;
}

export function membershipForOffice(me: Me | undefined, officeId?: string) {
  const resolved = resolveOfficeId(me, officeId);
  if (!resolved) {
    return undefined;
  }
  return (me?.memberships ?? []).find(
    (m) => m.active !== false && m.office.id === resolved,
  );
}

export function effectiveWorkMode(me: Me | undefined, officeId?: string): WorkMode {
  const membership = membershipForOffice(me, officeId);
  return membership?.office.workMode ?? "TEAM";
}

export function isSoloMode(me: Me | undefined, officeId?: string): boolean {
  return effectiveWorkMode(me, officeId) === "SOLO";
}

export function demoArticleIdForOffice(me: Me | undefined, officeId?: string): string | undefined {
  const membership = membershipForOffice(me, officeId);
  const id = membership?.office.demoArticleId;
  return id ?? undefined;
}