// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQuery } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type ReleaseGate = components["schemas"]["ReleaseGate"];
export type ArticlePublication = components["schemas"]["ArticlePublication"];

export function useReleaseGate(articleId: string) {
  return useQuery({
    queryKey: queryKeys.releaseGate(articleId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/release-gate", {
          params: { path: { id: articleId } },
        }),
      ),
    enabled: !!articleId,
  });
}

export function useArticlePublication(articleId: string, enabled = true) {
  return useQuery({
    queryKey: queryKeys.articlePublication(articleId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/publication", {
          params: { path: { id: articleId } },
        }),
      ),
    enabled: !!articleId && enabled,
  });
}