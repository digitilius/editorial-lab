// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useMutation, useQueryClient } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";

export type OnboardingPatch = components["schemas"]["OnboardingPatch"];

export function usePatchOnboarding() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (body: OnboardingPatch) =>
      unwrap(
        await apiClient.PATCH("/me/onboarding", {
          body,
        }),
      ),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: queryKeys.me });
    },
  });
}