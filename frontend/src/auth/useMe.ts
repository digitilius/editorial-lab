// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQuery } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";

export function useMe(enabled = true) {
  return useQuery({
    queryKey: queryKeys.me,
    queryFn: async () => unwrap(await apiClient.GET("/me")),
    enabled,
  });
}
