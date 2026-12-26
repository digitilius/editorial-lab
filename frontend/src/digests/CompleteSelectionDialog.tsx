// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Group, Modal, Stack, Text } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import { digestErrorMessage, shouldRefetchDigestOnError } from "./digestErrorMessage";

export function CompleteSelectionDialog({
  digestId,
  officeId,
  selectedCount,
  opened,
  onClose,
  flush,
  onCompleted,
  saveInFlight,
}: {
  digestId: string;
  officeId: string;
  selectedCount: number;
  opened: boolean;
  onClose: () => void;
  flush: () => Promise<boolean>;
  onCompleted: () => void;
  saveInFlight: boolean;
}) {
  const queryClient = useQueryClient();
  const [error, setError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: async () => {
      const saved = await flush();
      if (!saved) {
        throw new Error("SAVE_FAILED");
      }
      return unwrap(
        await apiClient.POST("/digests/{digestId}/actions/{action}", {
          params: { path: { digestId, action: "complete-selection" } },
          body: { override: false },
        }),
      );
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.digestsAll });
      void queryClient.invalidateQueries({ queryKey: queryKeys.digestsList(officeId) });
      void queryClient.invalidateQueries({ queryKey: queryKeys.digest(officeId, digestId) });
      void queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll });
      onCompleted();
      onClose();
    },
    onError: (err: unknown) => {
      if (err instanceof Error && err.message === "SAVE_FAILED") {
        setError("Не удалось сохранить изменения перед завершением отбора");
        return;
      }
      setError(digestErrorMessage(err, "complete"));
      if (shouldRefetchDigestOnError(err)) {
        void queryClient.invalidateQueries({ queryKey: queryKeys.digest(officeId, digestId) });
      }
    },
  });

  const confirmBody =
    selectedCount > 0
      ? `Будет запущено переводов: ${selectedCount}`
      : "Ни одна статья не выбрана. Переводы запущены не будут, дайджест будет завершён.";

  return (
    <Modal
      opened={opened}
      onClose={onClose}
      title="Завершить отбор и запустить переводы"
      centered
      onExitTransitionEnd={() => setError(null)}
    >
      <Stack gap="md">
        <Text size="sm">{confirmBody}</Text>
        {error ? (
          <Alert color="red" title="Ошибка">
            {error}
          </Alert>
        ) : null}
        <Group justify="flex-end">
          <Button variant="default" onClick={onClose}>
            Отмена
          </Button>
          <Button
            loading={mutation.isPending}
            disabled={saveInFlight}
            onClick={() => {
              setError(null);
              mutation.mutate();
            }}
          >
            Подтвердить
          </Button>
        </Group>
      </Stack>
    </Modal>
  );
}