// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Checkbox, Group, Stack, Text, Textarea } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import {
  effectiveRememberForDecision,
  formatDecisionDate,
  isFindingOpenForDecision,
} from "./findingDecisionUtils";
import { labelFindingStatus } from "./findingLabels";
import { decideFinding, type Finding } from "./findingsApi";

const DECIDED_STATUSES = new Set<Finding["status"]>(["accepted", "rejected", "withdrawn"]);

export type FindingDecisionControlsProps = {
  articleId: string;
  finding: Finding;
  canRemember: boolean;
  rememberAppliesToArticleOnly?: boolean;
};

export function FindingDecisionControls({
  articleId,
  finding,
  canRemember,
  rememberAppliesToArticleOnly = false,
}: FindingDecisionControlsProps) {
  const queryClient = useQueryClient();
  const [comment, setComment] = useState("");
  const [remember, setRemember] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: (decision: "accept" | "reject" | "withdraw") => {
      const trimmed = comment.trim();
      return decideFinding(finding.id, {
        decision,
        remember: effectiveRememberForDecision(decision, remember),
        ...(trimmed.length > 0 ? { comment: trimmed } : {}),
      });
    },
    onSuccess: async () => {
      setErrorMessage(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
    },
    onError: (error) => {
      setErrorMessage(error instanceof ApiError ? error.message : "Не удалось сохранить решение");
    },
  });

  if (DECIDED_STATUSES.has(finding.status)) {
    const parts: string[] = [labelFindingStatus(finding.status)];
    if (finding.decidedBy?.fullName) {
      parts.push(finding.decidedBy.fullName);
    }
    if (finding.decidedAt) {
      parts.push(formatDecisionDate(finding.decidedAt));
    }
    return (
      <Stack gap={4} data-testid="finding-decided-meta">
        <Text size="sm">{parts.join(" · ")}</Text>
        {finding.decisionComment ? (
          <Text size="sm" c="dimmed">
            {finding.decisionComment}
          </Text>
        ) : null}
      </Stack>
    );
  }

  if (!isFindingOpenForDecision(finding)) {
    return null;
  }

  const pending = mutation.isPending;

  return (
    <Stack gap="xs">
      {errorMessage ? (
        <Alert color="red" variant="light">
          {errorMessage}
        </Alert>
      ) : null}
      <Group gap="xs">
        <Button
          size="xs"
          variant="light"
          color="green"
          data-testid="finding-decision-accept"
          disabled={pending}
          loading={pending && mutation.variables === "accept"}
          onClick={() => mutation.mutate("accept")}
        >
          Принять
        </Button>
        <Button
          size="xs"
          variant="light"
          color="red"
          data-testid="finding-decision-reject"
          disabled={pending}
          loading={pending && mutation.variables === "reject"}
          onClick={() => mutation.mutate("reject")}
        >
          Отклонить
        </Button>
        <Button
          size="xs"
          variant="subtle"
          data-testid="finding-decision-withdraw"
          disabled={pending}
          loading={pending && mutation.variables === "withdraw"}
          onClick={() => mutation.mutate("withdraw")}
        >
          Снять
        </Button>
      </Group>
      <Textarea
        size="xs"
        placeholder="Комментарий к решению"
        value={comment}
        onChange={(event) => setComment(event.currentTarget.value)}
        disabled={pending}
        autosize
        minRows={1}
        maxRows={4}
      />
      {canRemember ? (
        <Stack gap={2}>
          <Checkbox
            size="xs"
            label="Больше не показывать (при отклонении)"
            checked={remember}
            onChange={(event) => setRemember(event.currentTarget.checked)}
            disabled={pending}
            data-testid="finding-decision-remember"
          />
          {rememberAppliesToArticleOnly ? (
            <Text size="xs" c="dimmed" data-testid="finding-decision-remember-article-hint">
              Только для этого материала
            </Text>
          ) : null}
        </Stack>
      ) : null}
    </Stack>
  );
}