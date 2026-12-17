// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components, operations } from "../api/schema";

export type Finding = components["schemas"]["Finding"];
export type Anchor = components["schemas"]["Anchor"];
export type FindingType = components["schemas"]["FindingType"];
export type FindingSeverity = components["schemas"]["FindingSeverity"];
export type FindingStatus = components["schemas"]["FindingStatus"];
export type AnchorStatus = components["schemas"]["AnchorStatus"];

export type FindingsFilters = NonNullable<operations["listFindings"]["parameters"]["query"]>;

export interface FindingsSource {
  listFindings(articleId: string, filters?: FindingsFilters): Promise<Finding[]>;
}
