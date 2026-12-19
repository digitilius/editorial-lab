// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Group, Stack, Text } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import type { Editor } from "@tiptap/core";
import { useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import { applySingleAutoFix, resolveAutoFixCandidate } from "./autoFix";
import { decideFinding, type Finding } from "./findingsApi";
import type { TrackedAnchor } from "./liveAnchorTracking";

export type FindingAutoFixControlProps = {
  articleId: string;
  finding: Finding;
  editor: Editor | null;
  tracked: readonly TrackedAnchor[];
  editable: boolean;
};

class AutoFixDecisionError extends Error {
  readonly applySucceeded = true;

  constructor(cause: unknown) {
    const message =
      cause instanceof ApiError
        ? cause.message
        : cause instanceof Error
          ? cause.message
          : "Не удалось сохранить решение";
    super(message);
    this.name = "AutoFixDecisionError";
    if (cause instanceof Error) {
      this.cause = cause;
    }
  }
}

function formatReplacePreview(replace: string): string {
  return replace.length > 0 ? replace : "(удалить)";
}

export function FindingAutoFixControl({
  articleId,
  finding,
  editor,
  tracked,
  editable,
}: FindingAutoFixControlProps) {
  const queryClient = useQueryClient();
  const [confirmRelocated, setConfirmRelocated] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const candidate = resolveAutoFixCandidate(finding, tracked);

  const mutation = useMutation({
    mutationFn: async () => {
      if (!editor || !candidate) throw new Error("Редактор недоступен");
      const applied = applySingleAutoFix(editor, candidate);
      if (!applied) throw new Error("Не удалось применить правку в тексте");
      try {
        return await decideFinding(finding.id, { decision: "accept", remember: false });
      } catch (error) {
        throw new AutoFixDecisionError(error);
      }
    },
    onSuccess: async () => {
      setErrorMessage(null);
      setConfirmRelocated(false);
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
    },
    onError: (error) => {
      if (error instanceof AutoFixDecisionError) {
        setErrorMessage(`Правка применена в тексте, но не удалось сохранить решение: ${error.message}`);
        return;
      }
      setErrorMessage(error instanceof Error ? error.message : "Не удалось сохранить решение");
    },
  });

  if (!editable || !editor || candidate == null) {
    return null;
  }

  const quote = finding.anchors[0]?.quote ?? "";
  const replaceLabel = formatReplacePreview(candidate.replace);
  const pending = mutation.isPending;

  const runApply = () => {
    setErrorMessage(null);
    mutation.mutate();
  };

  return (
    <Stack gap="xs">
      <Text size="sm" data-testid="finding-autofix-preview">
        «{quote}» → «{replaceLabel}»
      </Text>
      {errorMessage ? (
        <Alert color="red" variant="light">
          {errorMessage}
        </Alert>
      ) : null}
      {candidate.relocated && confirmRelocated ? (
        <Stack gap="xs">
          <Text size="sm">Якорь перепривязан — подтвердите замену</Text>
          <Group gap="xs">
            <Button
              size="xs"
              variant="light"
              data-testid="finding-autofix-confirm"
              loading={pending}
              disabled={pending}
              onClick={runApply}
            >
              Подтвердить замену
            </Button>
            <Button
              size="xs"
              variant="subtle"
              disabled={pending}
              onClick={() => setConfirmRelocated(false)}
            >
              Отмена
            </Button>
          </Group>
        </Stack>
      ) : (
        <Button
          size="xs"
          variant="light"
          data-testid="finding-autofix-apply"
          loading={pending}
          disabled={pending}
          onClick={() => {
            if (candidate.relocated) {
              setConfirmRelocated(true);
              return;
            }
            runApply();
          }}
        >
          Применить правку
        </Button>
      )}
    </Stack>
  );
}