// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Checkbox, Group, Stack, Text, Textarea } from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { actionErrorMessage, shouldInvalidatePanelOnActionError } from "../articles/actionErrorMessage";

type ActionPanel = components["schemas"]["ActionPanel"];
type ActionButton = components["schemas"]["ActionButton"];

export function ReleaseGateFooter({
  articleId,
  mandatoryOpenFindingsCount,
  standardsBlockingCount,
}: {
  articleId: string;
  mandatoryOpenFindingsCount: number;
  standardsBlockingCount: number;
}) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const [returnComment, setReturnComment] = useState("");
  const [overrideReason, setOverrideReason] = useState("");
  const [overrideConfirmed, setOverrideConfirmed] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const panelQuery = useQuery({
    queryKey: queryKeys.articlePanel(articleId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/panel", {
          params: { path: { id: articleId } },
        }),
      ),
  });

  const panel = panelQuery.data;
  const approveButton = useMemo(
    () => panel?.buttons.find((b: ActionButton) => b.action === "approve") ?? null,
    [panel],
  );
  const returnButton = useMemo(
    () => panel?.buttons.find((b: ActionButton) => b.action === "return") ?? null,
    [panel],
  );

  const blockerCount = panel?.blockers?.length ?? 0;
  // blockingCount includes the mandatory-findings row; standards warnings exclude it.
  const standardsNotPassed = Math.max(
    0,
    standardsBlockingCount - (mandatoryOpenFindingsCount > 0 ? 1 : 0),
  );
  const showOverrideBox =
    !!approveButton?.canOverride &&
    (mandatoryOpenFindingsCount > 0 || blockerCount > 0);

  const mutation = useMutation({
    mutationFn: async (action: "approve" | "return") => {
      const button = action === "approve" ? approveButton : returnButton;
      if (!button) throw new Error("Действие недоступно");
      if (action === "approve" && showOverrideBox) {
        if (overrideReason.trim().length === 0 || !overrideConfirmed) {
          throw new Error("Укажите причину и подтвердите ответственность");
        }
      }
      const body: components["schemas"]["ActionRequest"] = {
        override: action === "approve" && showOverrideBox,
      };
      if (action === "return" && returnComment.trim()) {
        body.comment = returnComment.trim();
      }
      if (action === "approve" && showOverrideBox) {
        body.reason = overrideReason.trim();
      }
      return (await unwrap(
        await apiClient.POST("/articles/{id}/actions/{action}", {
          params: { path: { id: articleId, action } },
          body,
        }),
      )) as ActionPanel;
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll });
      void queryClient.invalidateQueries({ queryKey: queryKeys.article(articleId) });
      void queryClient.invalidateQueries({ queryKey: queryKeys.articlePanel(articleId) });
      void navigate(`/articles/${articleId}`);
    },
    onError: (err: unknown) => {
      setError(actionErrorMessage(err));
      if (shouldInvalidatePanelOnActionError(err)) {
        void queryClient.invalidateQueries({ queryKey: queryKeys.articlePanel(articleId) });
      }
    },
  });

  const approveDisabledByOverride =
    showOverrideBox &&
    (overrideReason.trim().length === 0 || !overrideConfirmed);

  return (
    <Stack gap="sm">
      {standardsNotPassed > 0 ? (
        <Text size="sm" c="orange">
          Стандарты публикации: не пройдено пунктов — {standardsNotPassed}. Это не блокирует выпуск,
          решение остаётся за редактором.
        </Text>
      ) : null}
      {showOverrideBox ? (
        <Alert color="red" title="⚠ Выпуск с открытой обязательной находкой">
          <Stack gap="xs">
            <Text size="sm">
              По умолчанию выпуск заблокирован. Если вы решаете выпустить материал как есть,
              укажите причину: она сохранится в журнале решений и в карточке материала.
            </Text>
            <Textarea
              label="Причина обхода"
              value={overrideReason}
              onChange={(e) => setOverrideReason(e.currentTarget.value)}
              minRows={2}
              autosize
            />
            <Checkbox
              label="Подтверждаю: ответственность за решение беру на себя"
              checked={overrideConfirmed}
              onChange={(e) => setOverrideConfirmed(e.currentTarget.checked)}
            />
          </Stack>
        </Alert>
      ) : null}
      {error ? (
        <Alert color="red" py="xs" px="sm">
          {error}
        </Alert>
      ) : null}
      <Group justify="space-between">
        <Text size="sm" c="dimmed">
          После «Разрешить выпуск» ИИ-ассистент публикует запись и обновляет журнал глоссария.
        </Text>
        <Group align="flex-end">
          <Textarea
            label="Комментарий к возврату"
            value={returnComment}
            onChange={(e) => setReturnComment(e.currentTarget.value)}
            minRows={1}
            autosize
            maw={320}
          />
          <Button
            variant="default"
            disabled={!returnButton?.enabled || mutation.isPending}
            onClick={() => mutation.mutate("return")}
          >
            ↩ Вернуть на доработку
          </Button>
          <Button
            disabled={
              !approveButton?.enabled ||
              mutation.isPending ||
              (showOverrideBox && approveDisabledByOverride)
            }
            onClick={() => mutation.mutate("approve")}
          >
            Разрешить выпуск
          </Button>
        </Group>
      </Group>
    </Stack>
  );
}