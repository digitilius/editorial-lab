// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useMutation, useQueryClient } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";

export type OfficeWorkModePatch = components["schemas"]["OfficeWorkModePatch"];

export function usePatchOfficeWorkMode(officeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (body: OfficeWorkModePatch) =>
      unwrap(
        await apiClient.PATCH("/offices/{id}/work-mode", {
          params: { path: { id: officeId } },
          body,
        }),
      ),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: queryKeys.me });
    },
  });
}