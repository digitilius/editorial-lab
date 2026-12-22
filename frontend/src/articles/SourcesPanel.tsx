// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Button,
  Center,
  FileInput,
  Group,
  Loader,
  SegmentedControl,
  Stack,
  Text,
  Textarea,
  TextInput,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type FormEvent, useState } from "react";

import { queryKeys } from "../api/queryKeys";
import {
  addSourceFile,
  addSourceJson,
  deleteSource,
  listSources,
  SOURCE_FILE_ACCEPT,
  sourceMutationErrorMessage,
  sourceServerErrors,
  validateSourceForm,
  type SourceDocument,
  type SourceDocumentKind,
  type SourceFormKind,
} from "./sourcesApi";

const kindLabels: Record<SourceDocumentKind, string> = {
  url: "Ссылка",
  file: "Файл",
  note: "Заметка",
  transcript: "Расшифровка",
};

function formatDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("ru-RU", { dateStyle: "medium", timeStyle: "short" });
}

function SourceItemRow({
  source,
  canMutate,
  deleting,
  onDelete,
}: {
  source: SourceDocument;
  canMutate: boolean;
  deleting: boolean;
  onDelete: (id: string) => void;
}) {
  return (
    <Stack
      gap={4}
      data-testid={`source-item-${source.id}`}
      style={{ borderBottom: "1px solid var(--mantine-color-gray-3)", paddingBottom: 8 }}
    >
      <Group justify="space-between" align="flex-start" wrap="nowrap">
        <Stack gap={2} style={{ flex: 1, minWidth: 0 }}>
          <Text size="sm" fw={500}>
            {kindLabels[source.kind]}
            {source.title ? ` · ${source.title}` : ""}
          </Text>
          {source.kind === "url" && source.url && (
            <Anchor href={source.url} target="_blank" rel="noopener noreferrer" size="sm">
              {source.url}
            </Anchor>
          )}
          {(source.kind === "note" || source.kind === "transcript") && source.textPreview && (
            <Text size="sm">{source.textPreview}</Text>
          )}
          <Text size="xs" c="dimmed">
            {formatDate(source.addedAt)}
            {source.addedBy?.fullName ? ` · Добавил: ${source.addedBy.fullName}` : ""}
          </Text>
        </Stack>
        {canMutate && (
          <Button
            variant="subtle"
            color="red"
            size="xs"
            disabled={deleting}
            onClick={() => onDelete(source.id)}
          >
            Удалить
          </Button>
        )}
      </Group>
    </Stack>
  );
}

export function SourcesPanel({
  articleId,
  canMutate = true,
}: {
  articleId: string;
  canMutate?: boolean;
}) {
  const queryClient = useQueryClient();
  const [formKind, setFormKind] = useState<SourceFormKind>("note");
  const [title, setTitle] = useState("");
  const [text, setText] = useState("");
  const [url, setUrl] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [addError, setAddError] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const sourcesQuery = useQuery({
    queryKey: queryKeys.sourcesAll(articleId),
    queryFn: () => listSources(articleId),
  });

  const addMutation = useMutation({
    mutationFn: async () => {
      const trimmedTitle = title.trim() || undefined;
      if (formKind === "file") {
        if (!file) {
          throw new Error("missing file");
        }
        return addSourceFile(articleId, file, trimmedTitle);
      }
      if (formKind === "url") {
        return addSourceJson(articleId, {
          kind: "url",
          url: url.trim(),
          ...(trimmedTitle ? { title: trimmedTitle } : {}),
        });
      }
      return addSourceJson(articleId, {
        kind: formKind,
        text: text.trim(),
        ...(trimmedTitle ? { title: trimmedTitle } : {}),
      });
    },
    onSuccess: async () => {
      setTitle("");
      setText("");
      setUrl("");
      setFile(null);
      setFieldErrors({});
      setAddError(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.sourcesAll(articleId) });
    },
    onError: (error) => {
      const { fields, other } = sourceServerErrors(error);
      if (Object.keys(fields).length > 0) {
        setFieldErrors(fields);
      }
      if (other.length > 0) {
        setAddError(other.join(" "));
      } else if (Object.keys(fields).length === 0) {
        setAddError(sourceMutationErrorMessage("add", error));
      }
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (sourceId: string) => deleteSource(sourceId),
    onSuccess: async () => {
      setDeleteError(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.sourcesAll(articleId) });
    },
    onError: (error) => {
      setDeleteError(sourceMutationErrorMessage("delete", error));
    },
  });

  function resetFieldError(key: string): void {
    setFieldErrors((prev) => {
      if (!prev[key]) {
        return prev;
      }
      const next = { ...prev };
      delete next[key];
      return next;
    });
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    setAddError(null);
    const clientErrors = validateSourceForm(formKind, { text, url, file });
    if (Object.keys(clientErrors).length > 0) {
      setFieldErrors(clientErrors);
      return;
    }
    setFieldErrors({});
    addMutation.mutate();
  }

  const sources = sourcesQuery.data ?? [];

  return (
    <Stack gap="sm" data-testid="writer-sources-panel">
      {sourcesQuery.isPending && (
        <Center py="md">
          <Loader size="sm" aria-label="Загрузка источников" />
        </Center>
      )}

      {sourcesQuery.isError && (
        <Alert color="red" title="Не удалось загрузить источники">
          <Button variant="light" size="xs" mt="xs" onClick={() => void sourcesQuery.refetch()}>
            Повторить
          </Button>
        </Alert>
      )}

      {sourcesQuery.isSuccess && sources.length === 0 && (
        <Text size="sm" c="dimmed" data-testid="writer-sources-empty">
          Источников пока нет
        </Text>
      )}

      {sourcesQuery.isSuccess && sources.length > 0 && (
        <Stack gap="xs">
          {sources.map((source) => (
            <SourceItemRow
              key={source.id}
              source={source}
              canMutate={canMutate}
              deleting={deleteMutation.isPending && deleteMutation.variables === source.id}
              onDelete={(id) => deleteMutation.mutate(id)}
            />
          ))}
        </Stack>
      )}

      {canMutate && (
        <form onSubmit={handleSubmit}>
          <Stack gap="xs">
            <SegmentedControl
              value={formKind}
              onChange={(value) => setFormKind(value as SourceFormKind)}
              data={[
                { label: "Заметка", value: "note" },
                { label: "Расшифровка", value: "transcript" },
                { label: "Ссылка", value: "url" },
                { label: "Файл", value: "file" },
              ]}
            />
            <TextInput
              label="Название"
              placeholder="Необязательно"
              value={title}
              onChange={(event) => {
                setTitle(event.currentTarget.value);
                resetFieldError("title");
              }}
              error={fieldErrors.title}
            />
            {(formKind === "note" || formKind === "transcript") && (
              <Textarea
                label="Текст"
                value={text}
                onChange={(event) => {
                  setText(event.currentTarget.value);
                  resetFieldError("text");
                }}
                error={fieldErrors.text}
                minRows={3}
                autosize
              />
            )}
            {formKind === "url" && (
              <TextInput
                label="Ссылка"
                value={url}
                onChange={(event) => {
                  setUrl(event.currentTarget.value);
                  resetFieldError("url");
                }}
                error={fieldErrors.url}
              />
            )}
            {formKind === "file" && (
              <FileInput
                label="Файл"
                accept={SOURCE_FILE_ACCEPT}
                value={file}
                onChange={(value) => {
                  setFile(value);
                  resetFieldError("file");
                }}
                error={fieldErrors.file}
                clearable
              />
            )}
            <Button type="submit" data-testid="sources-add-submit" loading={addMutation.isPending}>
              Добавить
            </Button>
          </Stack>
        </form>
      )}

      {addError && (
        <Alert color="red" onClose={() => setAddError(null)} withCloseButton>
          {addError}
        </Alert>
      )}
      {deleteError && (
        <Alert color="red" onClose={() => setDeleteError(null)} withCloseButton>
          {deleteError}
        </Alert>
      )}
    </Stack>
  );
}