// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";
import type { Finding } from "./findingsSource";

export type Me = components["schemas"]["Me"];

export function isFindingOpenForDecision(finding: Finding): boolean {
  return finding.status === "open" || finding.status === "inProgress";
}

export function canRememberInOffice(me: Me | undefined, officeId: string): boolean {
  return (me?.memberships ?? []).some(
    (membership) =>
      membership.office.id === officeId && membership.role === "editor" && membership.active !== false,
  );
}

export function formatDecisionDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("ru-RU", { dateStyle: "medium", timeStyle: "short" });
}

export function effectiveRememberForDecision(decision: "accept" | "reject" | "withdraw", remember: boolean): boolean {
  return decision === "reject" && remember;
}