// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Button,
  Modal,
  Select,
  Stack,
  Switch,
  Text,
  Textarea,
  TextInput,
} from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import { labelFindingSeverity, labelFindingType } from "./findingLabels";
import { createFinding, type FindingCreate } from "./findingsApi";
import type { SelectionAnchor } from "./selectionAnchor";
import type { FindingSeverity } from "./findingsSource";

const MANUAL_FINDING_TYPES: FindingCreate["type"][] = [
  "comment",
  "gap",
  "fact",
  "style",
  "requirement",
  "risk",
];

const TYPE_OPTIONS = MANUAL_FINDING_TYPES.map((value) => ({
  value,
  label: labelFindingType(value),
}));

const SEVERITY_OPTIONS: { value: FindingSeverity; label: string }[] = [
  { value: "advisory", label: labelFindingSeverity("advisory") },
  { value: "mandatory", label: labelFindingSeverity("mandatory") },
];

function versionCommitHint(error: unknown): string | null {
  if (!(error instanceof ApiError) || error.status !== 422) return null;
  const detail = error.message;
  if (!detail.includes("committed article version")) return null;
  return "Чтобы привязать замечание к фрагменту, сначала зафиксируйте версию";
}

function CreateFindingForm({
  articleId,
  initialAnchor,
  onClose,
}: {
  articleId: string;
  initialAnchor: SelectionAnchor | null;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const [type, setType] = useState<FindingCreate["type"]>("comment");
  const [severity, setSeverity] = useState<FindingSeverity>("advisory");
  const [title, setTitle] = useState("");
  const [explanation, setExplanation] = useState("");
  const [selectionAnchor] = useState(initialAnchor);
  const [documentLevel, setDocumentLevel] = useState(initialAnchor === null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: () => {
      const trimmedTitle = title.trim();
      const body: FindingCreate = {
        type,
        severity,
        title: trimmedTitle,
        ...(explanation.trim() ? { explanation: explanation.trim() } : {}),
        ...(!documentLevel && selectionAnchor
          ? {
              anchors: [
                {
                  blockId: selectionAnchor.blockId,
                  start: selectionAnchor.start,
                  end: selectionAnchor.end,
                },
              ],
            }
          : {}),
      };
      return createFinding(articleId, body);
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
      onClose();
    },
    onError: (error) => {
      const hint = versionCommitHint(error);
      if (hint) {
        setErrorMessage(hint);
        return;
      }
      setErrorMessage(
        error instanceof ApiError ? error.message : error instanceof Error ? error.message : "Не удалось создать замечание",
      );
    },
  });

  const trimmedTitle = title.trim();
  const canSubmit = trimmedTitle.length > 0 && !mutation.isPending;

  return (
    <Stack gap="sm">
      {selectionAnchor ? (
        <Stack gap={4}>
          {!documentLevel ? (
            <Text size="sm">Привязка к выделенному фрагменту: «{selectionAnchor.quote}»</Text>
          ) : null}
          <Switch
            data-testid="create-finding-document-level"
            label="На весь документ"
            checked={documentLevel}
            onChange={(event) => setDocumentLevel(event.currentTarget.checked)}
          />
        </Stack>
      ) : (
        <Text size="sm">На весь документ</Text>
      )}

      <Select
        label="Тип"
        data={TYPE_OPTIONS}
        value={type}
        onChange={(value) => {
          if (value) setType(value as FindingCreate["type"]);
        }}
      />
      <Select
        label="Важность"
        data={SEVERITY_OPTIONS}
        value={severity}
        onChange={(value) => {
          if (value) setSeverity(value as FindingSeverity);
        }}
      />
      <TextInput
        data-testid="create-finding-title"
        label="Заголовок"
        required
        value={title}
        onChange={(event) => setTitle(event.currentTarget.value)}
      />
      <Textarea
        label="Пояснение"
        value={explanation}
        onChange={(event) => setExplanation(event.currentTarget.value)}
        minRows={2}
        autosize
      />

      {errorMessage ? (
        <Alert color="red" variant="light">
          {errorMessage}
        </Alert>
      ) : null}

      <Button
        data-testid="create-finding-submit"
        loading={mutation.isPending}
        disabled={!canSubmit}
        onClick={() => mutation.mutate()}
      >
        Создать
      </Button>
    </Stack>
  );
}

export function CreateFindingModal({
  articleId,
  opened,
  onClose,
  initialAnchor,
  formKey,
}: {
  articleId: string;
  opened: boolean;
  onClose: () => void;
  initialAnchor: SelectionAnchor | null;
  formKey: number;
}) {
  return (
    <Modal opened={opened} onClose={onClose} title="Добавить замечание" centered>
      {opened ? (
        <CreateFindingForm
          key={formKey}
          articleId={articleId}
          initialAnchor={initialAnchor}
          onClose={onClose}
        />
      ) : null}
    </Modal>
  );
}