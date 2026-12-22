// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  ActionIcon,
  Alert,
  Button,
  Center,
  Group,
  Loader,
  Stack,
  Text,
  Textarea,
  TextInput,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState } from "react";

import { queryKeys } from "../api/queryKeys";
import {
  addChildItem,
  addRootItem,
  BLANK_OUTLINE_ITEM_MESSAGE,
  buildPutBody,
  deleteItem,
  getOutline,
  hasBlankItemWithNonBlankDescendant,
  isStaleOutlineRevision,
  moveItemDown,
  moveItemUp,
  outlineMutationErrorMessage,
  outlineToWorking,
  putOutline,
  setItemText,
  type Outline,
  type OutlineItem,
  type OutlinePath,
  type WorkingOutline,
  workingSnapshotForCompare,
} from "./outlineApi";

function snapshotsEqual(a: WorkingOutline, b: WorkingOutline): boolean {
  return JSON.stringify(workingSnapshotForCompare(a)) === JSON.stringify(workingSnapshotForCompare(b));
}

function applyServerOutline(data: Outline): {
  working: WorkingOutline;
  baseRevision: number;
} {
  return {
    working: outlineToWorking(data),
    baseRevision: data.revision ?? 0,
  };
}

function OutlineItemEditor({
  item,
  path,
  depth,
  canMutate,
  onTextChange,
  onMoveUp,
  onMoveDown,
  onAddChild,
  onDelete,
  siblingIndex,
  siblingCount,
}: {
  item: OutlineItem;
  path: OutlinePath;
  depth: number;
  canMutate: boolean;
  onTextChange: (path: OutlinePath, text: string) => void;
  onMoveUp: (path: OutlinePath) => void;
  onMoveDown: (path: OutlinePath) => void;
  onAddChild: (path: OutlinePath) => void;
  onDelete: (path: OutlinePath) => void;
  siblingIndex: number;
  siblingCount: number;
}) {
  const testIdSuffix = item.id ? item.id : path.join("-");
  const children = item.children ?? [];

  return (
    <Stack gap={4}>
      <Group gap="xs" wrap="nowrap" align="flex-start" pl={depth * 16}>
        <TextInput
          style={{ flex: 1 }}
          value={item.text}
          readOnly={!canMutate}
          onChange={(event) => onTextChange(path, event.currentTarget.value)}
          data-testid={`outline-item-${testIdSuffix}`}
        />
        {canMutate && (
          <Group gap={4} wrap="nowrap">
            <ActionIcon
              variant="subtle"
              size="sm"
              aria-label="Вверх"
              disabled={siblingIndex <= 0}
              onClick={() => onMoveUp(path)}
            >
              ↑
            </ActionIcon>
            <ActionIcon
              variant="subtle"
              size="sm"
              aria-label="Вниз"
              disabled={siblingIndex >= siblingCount - 1}
              onClick={() => onMoveDown(path)}
            >
              ↓
            </ActionIcon>
            <ActionIcon
              variant="subtle"
              size="sm"
              aria-label="Добавить подпункт"
              onClick={() => onAddChild(path)}
            >
              +
            </ActionIcon>
            <ActionIcon
              variant="subtle"
              size="sm"
              color="red"
              aria-label="Удалить пункт"
              onClick={() => onDelete(path)}
            >
              ×
            </ActionIcon>
          </Group>
        )}
      </Group>
      {children.map((child, index) => (
        <OutlineItemEditor
          key={child.id ?? `${path.join("-")}-${index}`}
          item={child}
          path={[...path, index]}
          depth={depth + 1}
          canMutate={canMutate}
          onTextChange={onTextChange}
          onMoveUp={onMoveUp}
          onMoveDown={onMoveDown}
          onAddChild={onAddChild}
          onDelete={onDelete}
          siblingIndex={index}
          siblingCount={children.length}
        />
      ))}
    </Stack>
  );
}

export function OutlinePanel({
  articleId,
  canMutate = true,
}: {
  articleId: string;
  canMutate?: boolean;
}) {
  const queryClient = useQueryClient();
  const outlineQuery = useQuery({
    queryKey: queryKeys.outlineAll(articleId),
    queryFn: () => getOutline(articleId),
  });

  const [working, setWorking] = useState<WorkingOutline | null>(null);
  const [baseRevision, setBaseRevision] = useState(0);
  const [serverSnapshot, setServerSnapshot] = useState<WorkingOutline | null>(null);
  const [saveConflict, setSaveConflict] = useState(false);
  const [remoteChanged, setRemoteChanged] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [syncedUpdatedAt, setSyncedUpdatedAt] = useState<number | null>(null);

  const dirty = useMemo(() => {
    if (!working || !serverSnapshot) {
      return false;
    }
    return !snapshotsEqual(working, serverSnapshot);
  }, [working, serverSnapshot]);

  // Sync the editable copy with server data during render (not in an effect) so that
  // React re-renders once before painting. Unsaved local edits are never overwritten silently.
  const serverData = outlineQuery.data;
  if (serverData && syncedUpdatedAt !== outlineQuery.dataUpdatedAt) {
    setSyncedUpdatedAt(outlineQuery.dataUpdatedAt);
    const revision = serverData.revision ?? 0;
    if (!saveConflict) {
      if (dirty || remoteChanged) {
        if (revision !== baseRevision) {
          setRemoteChanged(true);
        }
      } else {
        const applied = applyServerOutline(serverData);
        setWorking(applied.working);
        setServerSnapshot(applied.working);
        setBaseRevision(applied.baseRevision);
        setRemoteChanged(false);
        setSaveError(null);
      }
    }
  }

  const saveMutation = useMutation({
    mutationFn: async (overwriteRevision?: number) => {
      if (!working) {
        throw new Error("missing working state");
      }
      if (hasBlankItemWithNonBlankDescendant(working.items)) {
        throw new Error(BLANK_OUTLINE_ITEM_MESSAGE);
      }
      const revision = overwriteRevision ?? baseRevision;
      const body = buildPutBody(revision, working);
      return putOutline(articleId, body);
    },
    onSuccess: (saved) => {
      const applied = applyServerOutline(saved);
      setWorking(applied.working);
      setServerSnapshot(applied.working);
      setBaseRevision(applied.baseRevision);
      setSaveConflict(false);
      setRemoteChanged(false);
      setSaveError(null);
      setValidationError(null);
      queryClient.setQueryData(queryKeys.outlineAll(articleId), saved);
    },
    onError: (error) => {
      if (error instanceof Error && error.message === BLANK_OUTLINE_ITEM_MESSAGE) {
        setValidationError(BLANK_OUTLINE_ITEM_MESSAGE);
        return;
      }
      if (isStaleOutlineRevision(error)) {
        setSaveConflict(true);
        setSaveError(null);
        return;
      }
      setSaveError(outlineMutationErrorMessage(error));
    },
  });

  async function loadServerPlan(): Promise<void> {
    const result = await outlineQuery.refetch();
    if (!result.data) {
      return;
    }
    const applied = applyServerOutline(result.data);
    setWorking(applied.working);
    setServerSnapshot(applied.working);
    setBaseRevision(applied.baseRevision);
    setSaveConflict(false);
    setRemoteChanged(false);
    setSaveError(null);
    setValidationError(null);
  }

  async function overwriteWithLocal(): Promise<void> {
    setSaveError(null);
    try {
      const latest = await getOutline(articleId);
      const revision = latest.revision ?? 0;
      await saveMutation.mutateAsync(revision);
    } catch (error) {
      if (isStaleOutlineRevision(error)) {
        setSaveConflict(true);
      } else if (error instanceof Error && error.message === BLANK_OUTLINE_ITEM_MESSAGE) {
        setValidationError(BLANK_OUTLINE_ITEM_MESSAGE);
      } else {
        setSaveError(outlineMutationErrorMessage(error));
      }
    }
  }

  function cancelEdits(): void {
    const data = outlineQuery.data;
    if (!data) {
      return;
    }
    const applied = applyServerOutline(data);
    setWorking(applied.working);
    setServerSnapshot(applied.working);
    setBaseRevision(applied.baseRevision);
    setSaveConflict(false);
    setRemoteChanged(false);
    setSaveError(null);
    setValidationError(null);
  }

  function patchItems(map: (items: OutlineItem[]) => OutlineItem[]): void {
    setWorking((prev) => {
      if (!prev) {
        return prev;
      }
      return { ...prev, items: map(prev.items) };
    });
    setValidationError(null);
  }

  if (outlineQuery.isPending) {
    return (
      <Center py="md" data-testid="writer-outline-panel">
        <Loader size="sm" aria-label="Загрузка плана" />
      </Center>
    );
  }

  if (working === null) {
    if (outlineQuery.isError) {
      return (
        <Stack gap="sm" data-testid="writer-outline-panel">
          <Alert color="red" title="Не удалось загрузить план">
            <Button variant="light" size="xs" mt="xs" onClick={() => void outlineQuery.refetch()}>
              Повторить
            </Button>
          </Alert>
        </Stack>
      );
    }
    return (
      <Center py="md" data-testid="writer-outline-panel">
        <Loader size="sm" aria-label="Загрузка плана" />
      </Center>
    );
  }

  return (
    <Stack gap="sm" data-testid="writer-outline-panel">
      {outlineQuery.isError && (
        <Alert color="red" title="Не удалось загрузить план">
          <Button variant="light" size="xs" mt="xs" onClick={() => void outlineQuery.refetch()}>
            Повторить
          </Button>
        </Alert>
      )}

      {remoteChanged && !saveConflict && (
        <Alert color="blue" title="План на сервере обновился" data-testid="outline-remote-changed">
          <Button variant="light" size="xs" mt="xs" onClick={() => void loadServerPlan()}>
            Загрузить актуальный план
          </Button>
        </Alert>
      )}

      {saveConflict && (
        <Alert color="yellow" title="План был изменён другим участником или агентом" data-testid="outline-conflict">
          <Group gap="xs" mt="xs">
            <Button variant="light" size="xs" onClick={() => void loadServerPlan()}>
              Загрузить серверный план
            </Button>
            <Button
              variant="light"
              size="xs"
              loading={saveMutation.isPending}
              onClick={() => void overwriteWithLocal()}
            >
              Сохранить мои изменения поверх
            </Button>
          </Group>
        </Alert>
      )}

      <TextInput
        label="Тезис"
        placeholder="Тезис"
        value={working.thesis}
        readOnly={!canMutate}
        onChange={(event) =>
          setWorking((prev) => (prev ? { ...prev, thesis: event.currentTarget.value } : prev))
        }
      />
      <Textarea
        label="Угол"
        placeholder="Угол"
        value={working.angle}
        readOnly={!canMutate}
        autosize
        minRows={2}
        onChange={(event) =>
          setWorking((prev) => (prev ? { ...prev, angle: event.currentTarget.value } : prev))
        }
      />

      {working.items.length === 0 ? (
        <Text size="sm" c="dimmed" data-testid="writer-outline-empty">
          План пока не составлен
        </Text>
      ) : (
        <Stack gap="xs">
          {working.items.map((item, index) => (
            <OutlineItemEditor
              key={item.id ?? `root-${index}`}
              item={item}
              path={[index]}
              depth={0}
              canMutate={canMutate}
              onTextChange={(path, text) => patchItems((items) => setItemText(items, path, text))}
              onMoveUp={(path) => patchItems((items) => moveItemUp(items, path))}
              onMoveDown={(path) => patchItems((items) => moveItemDown(items, path))}
              onAddChild={(path) => patchItems((items) => addChildItem(items, path))}
              onDelete={(path) => patchItems((items) => deleteItem(items, path))}
              siblingIndex={index}
              siblingCount={working.items.length}
            />
          ))}
        </Stack>
      )}

      <Group gap="sm">
        {canMutate && (
          <>
            <Button variant="light" size="xs" onClick={() => patchItems((items) => addRootItem(items))}>
              Добавить пункт
            </Button>
            <Button
              size="xs"
              data-testid="outline-save"
              disabled={!dirty || saveConflict}
              loading={saveMutation.isPending}
              onClick={() => saveMutation.mutate(undefined)}
            >
              Сохранить
            </Button>
            <Button variant="subtle" size="xs" disabled={!dirty} onClick={cancelEdits}>
              Отменить изменения
            </Button>
          </>
        )}
        {dirty && (
          <Text size="xs" c="dimmed">
            Есть несохранённые изменения
          </Text>
        )}
        <Text size="xs" c="dimmed" data-testid="outline-revision">
          Версия плана: {baseRevision}
        </Text>
      </Group>

      {validationError && (
        <Alert color="red" onClose={() => setValidationError(null)} withCloseButton>
          {validationError}
        </Alert>
      )}
      {saveError && (
        <Alert color="red" onClose={() => setSaveError(null)} withCloseButton>
          {saveError}
        </Alert>
      )}
    </Stack>
  );
}