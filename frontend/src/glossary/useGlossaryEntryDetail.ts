// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQuery } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";

export function useGlossaryEntryDetail(entryId: string | undefined) {
  return useQuery({
    queryKey: queryKeys.glossaryEntryDetail(entryId ?? ""),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/glossary-entries/{entryId}", {
          params: { path: { entryId: entryId! } },
        }),
      ),
    enabled: !!entryId,
  });
}