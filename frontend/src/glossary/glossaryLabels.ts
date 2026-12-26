// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

export type DictionaryEntryStatus = components["schemas"]["DictionaryEntryStatus"];
export type GlossaryDecisionValue = components["schemas"]["GlossaryDecisionValue"];

export function labelDictionaryEntryStatus(status: DictionaryEntryStatus | undefined): string {
  switch (status) {
    case "APPROVED":
      return "Утверждён";
    case "PENDING_REVIEW":
      return "На решение";
    case "ARCHIVED":
      return "В архиве";
    default:
      return "—";
  }
}

export function labelGlossaryDecision(decision: GlossaryDecisionValue): string {
  return decision === "approve" ? "Утверждён" : "Отклонён";
}