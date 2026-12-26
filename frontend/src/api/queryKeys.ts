// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { FindingsFilters } from "../findings/findingsSource";

export type { FindingsFilters };

export interface ActionsFilters {
  office?: string;
  subjectType?: string;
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
  articlePanel: (id: string) => ["article", id, "panel"] as const,
  articlePublication: (id: string) => ["article", id, "publication"] as const,
  releaseGate: (id: string) => ["article", id, "release-gate"] as const,
  findingsPrefix: ["findings"] as const,
  findingsAll: (articleId: string) => ["findings", articleId] as const,
  findings: (articleId: string, filters: FindingsFilters = {}) =>
    ["findings", articleId, filters] as const,
  passportPrefix: ["passport"] as const,
  passport: (articleId: string) => ["passport", articleId] as const,
  sourcesPrefix: ["sources"] as const,
  sourcesAll: (articleId: string) => ["sources", articleId] as const,
  outlinePrefix: ["outline"] as const,
  outlineAll: (articleId: string) => ["outline", articleId] as const,
  chatPrefix: ["chat"] as const,
  chatAll: (articleId: string) => ["chat", articleId] as const,
  discussion: (findingId: string) => ["discussion", findingId] as const,
  digestsAll: ["digests"] as const,
  digestsList: (officeId: string) => ["digests", "list", officeId] as const,
  digest: (officeId: string, digestId: string) => ["digests", officeId, digestId] as const,
  glossaryAll: ["glossary"] as const,
  officeDictionaries: (officeId: string) => ["glossary", "dictionaries", officeId] as const,
  dictionaryEntries: (officeId: string, dictionaryId: string) =>
    ["glossary", "entries", officeId, dictionaryId] as const,
  glossaryEntryDetail: (entryId: string) => ["glossary", "entry", entryId] as const,
  glossaryDecisions: (officeId: string, filters: { entryId?: string; articleId?: string } = {}) =>
    ["glossary", "decisions", officeId, filters] as const,
};
