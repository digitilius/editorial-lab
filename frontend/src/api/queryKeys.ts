// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export interface ActionsFilters {
  office?: string;
  state?: string;
  deadlineBefore?: string;
}

export interface ArticlesFilters {
  office?: string;
  state?: string;
  q?: string;
  page?: number;
}

/** Central TanStack Query keys so lists and live updates invalidate the same caches. */
export const queryKeys = {
  me: ["me"] as const,
  actionsAll: ["actions"] as const,
  actions: (filters: ActionsFilters) => ["actions", filters] as const,
  articlesAll: ["articles"] as const,
  articles: (filters: ArticlesFilters) => ["articles", filters] as const,
  article: (id: string) => ["article", id] as const,
};
