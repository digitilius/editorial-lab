// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useMutation, useQueryClient } from "@tanstack/react-query";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type GlossaryEntryDetail = components["schemas"]["GlossaryEntryDetail"];
export type GlossaryPanelAction = components["schemas"]["GlossaryPanelAction"];

function panelButtonEnabled(
  detail: GlossaryEntryDetail,
  action: GlossaryPanelAction,
): boolean {
  return (detail.actionPanel.buttons ?? []).some((b) => b.action === action && b.enabled === true);
}

export function useGlossaryDecisionSubmit({
  articleId,
  onSuccess,
  onError,
}: {
  articleId?: string;
  onSuccess?: () => void;
  onError?: (error: unknown) => void;
}) {
  const queryClient = useQueryClient();

  const invalidate = async (entryId: string, officeId: string, dictionaryId: string) => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: queryKeys.glossaryEntryDetail(entryId) }),
      queryClient.invalidateQueries({
        queryKey: queryKeys.dictionaryEntries(officeId, dictionaryId),
      }),
      queryClient.invalidateQueries({ queryKey: queryKeys.glossaryDecisions(officeId) }),
      queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll }),
      articleId
        ? queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) })
        : Promise.resolve(),
    ]);
  };

  return useMutation({
    mutationFn: async ({
      detail,
      decision,
      rationale,
      preferred,
    }: {
      detail: GlossaryEntryDetail;
      decision: GlossaryPanelAction;
      rationale: string;
      preferred: string;
    }) => {
      const entry = detail.entry;
      const entryId = entry.id!;
      const officeId = detail.officeId;
      const dictionaryId = detail.dictionaryId;

      const currentPreferred = entry.preferred?.trim() ?? "";
      if (decision === "approve" && preferred && preferred !== currentPreferred) {
        unwrap(
          await apiClient.PATCH("/offices/{id}/dictionaries/{d}/entries/{e}", {
            params: {
              path: { id: officeId, d: dictionaryId, e: entryId },
            },
            body: { term: entry.term, preferred },
          }),
        );
      }

      if (panelButtonEnabled(detail, decision)) {
        return unwrap(
          await apiClient.POST("/glossary-entries/{entryId}/actions/{action}", {
            params: { path: { entryId, action: decision } },
            body: { reason: rationale || undefined, override: false },
          }),
        );
      }

      if (detail.directDecisionAllowed) {
        return unwrap(
          await apiClient.POST("/offices/{id}/glossary-decisions", {
            params: { path: { id: officeId } },
            body: {
              entryId,
              decision,
              rationale: rationale || undefined,
              articleId: articleId ?? null,
            },
          }),
        );
      }

      throw new Error("DECISION_UNAVAILABLE");
    },
    onSuccess: async (_data, variables) => {
      const { detail } = variables;
      await invalidate(detail.entry.id!, detail.officeId, detail.dictionaryId);
      onSuccess?.();
    },
    onError: (error) => {
      onError?.(error);
    },
  });
}