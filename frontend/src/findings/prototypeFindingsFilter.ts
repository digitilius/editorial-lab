// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Finding, FindingStatus } from "./findingsSource";

const ACTIVE: ReadonlySet<FindingStatus> = new Set(["open", "inProgress"]);

export function filterPrototypeFindings(
  findings: readonly Finding[],
  showAllStatuses: boolean,
): Finding[] {
  return showAllStatuses ? [...findings] : findings.filter((finding) => ACTIVE.has(finding.status));
}