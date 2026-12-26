// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { isFindingOpenForDecision } from "../findings/findingDecisionUtils";
import type { Finding } from "../findings/findingsApi";

export function countGlossaryFindings(entryId: string, findings: readonly Finding[]): number {
  return findings.filter(
    (finding) => finding.glossaryEntryId === entryId && isFindingOpenForDecision(finding),
  ).length;
}

export function listGlossaryOccurrenceFindingIds(
  entryId: string,
  findings: readonly Finding[],
): string[] {
  return findings
    .filter(
      (finding) => finding.glossaryEntryId === entryId && isFindingOpenForDecision(finding),
    )
    .map((finding) => finding.id);
}