// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { ARTICLE_STATES, articleStateLabel } from "../api/labels";
import type { components } from "../api/schema";

type Membership = components["schemas"]["Membership"];

/** Office filter options from the user's active memberships, one per office. */
export function officeOptions(memberships: Membership[] | undefined) {
  const seen = new Set<string>();
  const options: { value: string; label: string }[] = [{ value: "", label: "Все редакции" }];
  for (const m of memberships ?? []) {
    if (m.active === false) continue;
    if (seen.has(m.office.id)) continue;
    seen.add(m.office.id);
    options.push({ value: m.office.id, label: m.office.name });
  }
  return options;
}

export const stateOptions = [
  { value: "", label: "Любое состояние" },
  ...ARTICLE_STATES.map((s) => ({ value: s, label: articleStateLabel[s] })),
];
