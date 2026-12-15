// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Group, Text } from "@mantine/core";

import type { DraftSaveState } from "./useDraftAutosave";

export function DraftSaveStatus({
  state,
  onRetry,
  onReload,
  onOverwrite,
}: {
  state: DraftSaveState;
  onRetry: () => void;
  onReload: () => void;
  onOverwrite: () => void;
}) {
  if (state.status === "idle") return null;
  if (state.status === "pending" || state.status === "saving") {
    return (
      <Text size="sm" c="dimmed" role="status">
        Сохранение…
      </Text>
    );
  }
  if (state.status === "saved") {
    const time = state.savedAt?.toLocaleTimeString("ru-RU", {
      hour: "2-digit",
      minute: "2-digit",
    });
    return (
      <Text size="sm" c="dimmed" role="status">
        Сохранено в {time}
      </Text>
    );
  }
  if (state.status === "error") {
    return (
      <Alert color="red" title="Ошибка сохранения">
        <Group justify="space-between" align="center" wrap="wrap">
          <Text size="sm">{state.message}</Text>
          <Button size="xs" variant="light" onClick={onRetry}>
            Повторить
          </Button>
        </Group>
      </Alert>
    );
  }
  return (
    <Alert color="yellow" title="Конфликт изменений">
      <Text size="sm">
        На сервере есть более новая версия. Локальный текст сохранён в редакторе: нажмите
        «Перезаписать», чтобы сохранить его поверх серверной версии. Загрузка с сервера заменит
        локальный текст.
      </Text>
      {state.message && <Text size="xs">{state.message}</Text>}
      <Group mt="sm">
        <Button size="xs" variant="default" onClick={onReload}>
          Загрузить с сервера
        </Button>
        <Button size="xs" color="yellow" onClick={onOverwrite}>
          Перезаписать
        </Button>
      </Group>
    </Alert>
  );
}
