// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Group, Stack, Text } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import type { Editor } from "@tiptap/core";
import { useEffect, useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import { buildAnchorIndex, resolveAnchor } from "../findings/anchorPositions";
import {
  applyProposedChange,
  applyProposedChangeFailureMessage,
} from "./applyProposedChange";
import { chatMutationErrorMessage, decideProposal, type ChatMessage } from "./chatApi";
import { documentSchemaPlainText } from "./documentSchemaPlainText";

class ProposalApplyError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "ProposalApplyError";
  }
}

export type ChatProposalBlockProps = {
  articleId: string;
  message: ChatMessage;
  editor: Editor | null | undefined;
  canDecide: boolean;
};

function formatReplacementPreview(replacement: NonNullable<ChatMessage["proposedChange"]>["replacement"]): string {
  const plain = documentSchemaPlainText(replacement);
  return plain.length > 0 ? plain : "(удалить)";
}

function isOpenProposal(message: ChatMessage): boolean {
  if (!message.proposedChange) {
    return false;
  }
  const status = message.proposalStatus;
  return status === "open" || status == null;
}

export function ChatProposalBlock({
  articleId,
  message,
  editor,
  canDecide,
}: ChatProposalBlockProps) {
  const queryClient = useQueryClient();
  const proposedChange = message.proposedChange;
  const [, setEditorRevision] = useState(0);
  const [localError, setLocalError] = useState<string | null>(null);
  const [appliedPendingDecision, setAppliedPendingDecision] = useState(false);
  const [decisionSaveError, setDecisionSaveError] = useState<string | null>(null);

  useEffect(() => {
    if (!editor) {
      return;
    }
    const bump = () => setEditorRevision((value) => value + 1);
    editor.on("update", bump);
    editor.on("transaction", bump);
    return () => {
      editor.off("update", bump);
      editor.off("transaction", bump);
    };
  }, [editor]);

  const decideMutation = useMutation({
    mutationFn: async (decision: "accept" | "reject") => {
      if (decision === "reject") {
        return decideProposal(message.id, "reject");
      }

      if (!editor) {
        throw new ProposalApplyError(applyProposedChangeFailureMessage("noEditor"));
      }

      if (!appliedPendingDecision) {
        const applied = applyProposedChange(editor, proposedChange!);
        if (!applied.ok) {
          throw new ProposalApplyError(applyProposedChangeFailureMessage(applied.reason));
        }
      }

      return decideProposal(message.id, "accept");
    },
    onSuccess: (updated) => {
      setLocalError(null);
      setDecisionSaveError(null);
      setAppliedPendingDecision(false);
      queryClient.setQueryData<ChatMessage[]>(queryKeys.chatAll(articleId), (list) =>
        list?.map((entry) => (entry.id === updated.id ? updated : entry)),
      );
    },
    onError: (error, decision) => {
      if (decision === "accept" && error instanceof ProposalApplyError) {
        setLocalError(error.message);
        setAppliedPendingDecision(false);
        return;
      }
      if (decision === "accept") {
        setAppliedPendingDecision(true);
        if (error instanceof ApiError && error.status === 409) {
          void queryClient.invalidateQueries({ queryKey: queryKeys.chatAll(articleId) });
        }
        setDecisionSaveError(
          `Правка применена, но решение не сохранено: ${chatMutationErrorMessage("decide", error)}`,
        );
        return;
      }
      setLocalError(chatMutationErrorMessage("decide", error));
    },
  });

  if (!proposedChange) {
    return null;
  }

  const anchors = proposedChange.anchors;
  if (!anchors || anchors.length !== 1) {
    return null;
  }

  const anchor = anchors[0]!;
  const originalQuote = anchor.quote ?? "";
  const replacementLabel = formatReplacementPreview(proposedChange.replacement);
  const status = message.proposalStatus;
  const open = isOpenProposal(message);
  const hasEditor = editor != null;
  const editorEditable = hasEditor && editor.isEditable;

  let canApply = false;
  let anchorBlocked = false;
  if (open && hasEditor && editorEditable) {
    const resolution = resolveAnchor(buildAnchorIndex(editor!.getJSON()), anchor);
    canApply = resolution.status === "resolved" && !resolution.point;
    anchorBlocked = !canApply;
  }

  const showDecisionButtons = open && canDecide && editorEditable;

  return (
    <Stack gap="xs" mt="xs" data-testid={`writer-chat-proposal-${message.id}`}>
      <Text size="xs" c="dimmed">
        Было: {originalQuote}
      </Text>
      <Text size="xs" c="dimmed">
        Станет: {replacementLabel}
      </Text>
      {status === "accepted" ? (
        <Text size="xs" fw={500}>
          Принято
        </Text>
      ) : null}
      {status === "rejected" ? (
        <Text size="xs" fw={500}>
          Отклонено
        </Text>
      ) : null}
      {open && !hasEditor ? (
        <Text size="xs" c="dimmed">
          Правку можно применить в редакторе текста
        </Text>
      ) : null}
      {open && hasEditor && anchorBlocked ? (
        <Text size="xs" c="red" data-testid="writer-proposal-accept-blocked">
          Фрагмент изменился, правку нельзя применить
        </Text>
      ) : null}
      {localError ? (
        <Alert color="red" variant="light">
          {localError}
        </Alert>
      ) : null}
      {decisionSaveError ? (
        <Alert color="yellow" variant="light">
          <Stack gap="xs">
            <Text size="sm">{decisionSaveError}</Text>
            <Button
              size="xs"
              variant="light"
              data-testid={`writer-proposal-retry-decision-${message.id}`}
              loading={decideMutation.isPending}
              onClick={() => decideMutation.mutate("accept")}
            >
              Повторить сохранение
            </Button>
          </Stack>
        </Alert>
      ) : null}
      {showDecisionButtons ? (
        <Group gap="xs">
          <Button
            size="xs"
            variant="light"
            data-testid={`writer-proposal-accept-${message.id}`}
            disabled={!canApply || appliedPendingDecision || decideMutation.isPending}
            loading={decideMutation.isPending && decideMutation.variables === "accept"}
            onClick={() => {
              setLocalError(null);
              decideMutation.mutate("accept");
            }}
          >
            Принять
          </Button>
          <Button
            size="xs"
            variant="default"
            data-testid={`writer-proposal-reject-${message.id}`}
            disabled={decideMutation.isPending}
            loading={decideMutation.isPending && decideMutation.variables === "reject"}
            onClick={() => {
              setLocalError(null);
              decideMutation.mutate("reject");
            }}
          >
            Отклонить
          </Button>
        </Group>
      ) : null}
    </Stack>
  );
}