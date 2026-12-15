// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Checkbox, Modal, Stack, Textarea } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { actionErrorMessage, shouldInvalidatePanelOnActionError } from "./actionErrorMessage";

type ActionButton = components["schemas"]["ActionButton"];
type ActionPanel = components["schemas"]["ActionPanel"];

export function PanelActionDialog({
  articleId,
  button,
  opened,
  onClose,
  onSuccess,
  flush,
}: {
  articleId: string;
  button: ActionButton | null;
  opened: boolean;
  onClose: () => void;
  onSuccess: () => void;
  flush?: () => Promise<boolean>;
}) {
  const queryClient = useQueryClient();
  const [comment, setComment] = useState("");
  const [reason, setReason] = useState("");
  const [override, setOverride] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const requiresReason = !!button?.requiresReason || (!!button?.canOverride && override);
  const reasonMissing = requiresReason && reason.trim().length === 0;

  const mutation = useMutation({
    mutationFn: async () => {
      if (!button) throw new Error("Не выбрано действие");
      if (flush) {
        const saved = await flush();
        if (!saved) throw new Error("Сначала сохраните черновик");
      }
      const trimmedComment = comment.trim();
      const trimmedReason = reason.trim();
      // The generated type makes override required (it has a default), so it is always sent.
      const body: components["schemas"]["ActionRequest"] = {
        override: !!button.canOverride && override,
      };
      if (trimmedComment) body.comment = trimmedComment;
      if (trimmedReason) body.reason = trimmedReason;
      return (await unwrap(
        await apiClient.POST("/articles/{id}/actions/{action}", {
          params: { path: { id: articleId, action: button.action } },
          body,
        }),
      )) as ActionPanel;
    },
    onSuccess: (panel) => {
      queryClient.setQueryData(["article", articleId, "panel"], panel);
      void queryClient.invalidateQueries({ queryKey: ["actions"] });
      void queryClient.invalidateQueries({ queryKey: ["articles"] });
      void queryClient.invalidateQueries({ queryKey: ["article", articleId] });
      onSuccess();
    },
    onError: (err: unknown) => {
      setError(actionErrorMessage(err));
      if (shouldInvalidatePanelOnActionError(err)) {
        void queryClient.invalidateQueries({ queryKey: ["article", articleId, "panel"] });
      }
    },
  });

  return (
    <Modal opened={opened} onClose={onClose} title={button?.label ?? "Действие"} centered>
      <Stack gap="sm">
        {button?.requiresReason ? (
          <Textarea
            label="Причина"
            value={reason}
            onChange={(event) => setReason(event.currentTarget.value)}
            minRows={2}
            autosize
            required
          />
        ) : (
          <>
            <Textarea
              label="Комментарий"
              value={comment}
              onChange={(event) => setComment(event.currentTarget.value)}
              minRows={2}
              autosize
            />
            {button?.canOverride && override && (
              <Textarea
                label="Причина"
                value={reason}
                onChange={(event) => setReason(event.currentTarget.value)}
                minRows={2}
                autosize
                required
              />
            )}
          </>
        )}
        {button?.canOverride && (
          <Checkbox
            label="Пройти несмотря на блокеры"
            checked={override}
            onChange={(event) => setOverride(event.currentTarget.checked)}
          />
        )}
        {error && (
          <Alert color="red" py="xs" px="sm">
            {error}
          </Alert>
        )}
        <Button
          loading={mutation.isPending}
          disabled={reasonMissing}
          onClick={() => {
            setError(null);
            mutation.mutate();
          }}
        >
          Подтвердить
        </Button>
        <Button variant="default" onClick={onClose} disabled={mutation.isPending}>
          Отмена
        </Button>
      </Stack>
    </Modal>
  );
}
