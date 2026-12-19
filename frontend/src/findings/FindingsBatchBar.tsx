// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Checkbox, Group, Paper, Text } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import { effectiveRememberForDecision } from "./findingDecisionUtils";
import { decideFindingsBatch } from "./findingsApi";

export type FindingsBatchBarProps = {
  articleId: string;
  selectedIds: readonly string[];
  canRemember: boolean;
  onClearSelection: () => void;
};

export function FindingsBatchBar({
  articleId,
  selectedIds,
  canRemember,
  onClearSelection,
}: FindingsBatchBarProps) {
  const queryClient = useQueryClient();
  const [remember, setRemember] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: (decision: "accept" | "reject" | "withdraw") =>
      decideFindingsBatch({
        findingIds: [...selectedIds],
        decision: {
          decision,
          remember: effectiveRememberForDecision(decision, remember),
        },
      }),
    onSuccess: async () => {
      setErrorMessage(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
      onClearSelection();
    },
    onError: (error) => {
      setErrorMessage(error instanceof ApiError ? error.message : "Не удалось применить решение");
    },
  });

  const count = selectedIds.length;
  const pending = mutation.isPending;

  return (
    <Paper withBorder p="sm" data-testid="findings-batch-bar">
      <Group gap="md" wrap="wrap" align="center">
        <Text size="sm" fw={500}>
          Выбрано: {count}
        </Text>
        {canRemember ? (
          <Checkbox
            size="xs"
            label="Больше не показывать (при отклонении)"
            checked={remember}
            onChange={(event) => setRemember(event.currentTarget.checked)}
            disabled={pending}
            data-testid="findings-batch-remember"
          />
        ) : null}
        <Button
          size="xs"
          variant="light"
          color="green"
          data-testid="findings-batch-accept"
          disabled={pending || count === 0}
          loading={pending && mutation.variables === "accept"}
          onClick={() => mutation.mutate("accept")}
        >
          Принять выбранные
        </Button>
        <Button
          size="xs"
          variant="light"
          color="red"
          data-testid="findings-batch-reject"
          disabled={pending || count === 0}
          loading={pending && mutation.variables === "reject"}
          onClick={() => mutation.mutate("reject")}
        >
          Отклонить выбранные
        </Button>
        <Button
          size="xs"
          variant="subtle"
          data-testid="findings-batch-withdraw"
          disabled={pending || count === 0}
          loading={pending && mutation.variables === "withdraw"}
          onClick={() => mutation.mutate("withdraw")}
        >
          Снять выбранные
        </Button>
        <Button size="xs" variant="default" disabled={pending} onClick={onClearSelection}>
          Сбросить выбор
        </Button>
      </Group>
      {errorMessage ? (
        <Alert color="red" variant="light" mt="sm">
          {errorMessage}
        </Alert>
      ) : null}
    </Paper>
  );
}