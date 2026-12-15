// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Badge, Button, Group, Loader, Stack, Text } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useState } from "react";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { PanelActionDialog } from "./PanelActionDialog";

type ActionButton = components["schemas"]["ActionButton"];
type ArticleState = components["schemas"]["ArticleState"];

const stateLabels: Record<ArticleState, string> = {
  assignment: "Назначение",
  draft: "Черновик",
  review: "На проверке",
  meaningClosed: "Смысл закрыт",
  readyToRelease: "Готов к выпуску",
  published: "Опубликован",
  rejected: "Отклонён",
};

export function ActionPanelHeader({
  articleId,
  flush,
}: {
  articleId: string;
  flush?: () => Promise<boolean>;
}) {
  const [selected, setSelected] = useState<ActionButton | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const panelQuery = useQuery({
    queryKey: ["article", articleId, "panel"],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/panel", {
          params: { path: { id: articleId } },
        }),
      ),
  });

  if (panelQuery.isPending) {
    return <Loader size="sm" aria-label="Загрузка панели" />;
  }

  if (panelQuery.error || !panelQuery.data) {
    const message =
      panelQuery.error instanceof ApiError
        ? panelQuery.error.message
        : "Не удалось загрузить панель.";
    return (
      <Alert color="red" title="Не удалось загрузить панель" py="xs" px="sm">
        <Group gap="sm" align="center" wrap="wrap">
          <Text size="sm">{message}</Text>
          <Button size="xs" variant="light" onClick={() => void panelQuery.refetch()}>
            Повторить
          </Button>
        </Group>
      </Alert>
    );
  }

  const panel = panelQuery.data;
  const assignee = panel.assignee?.fullName;

  return (
    <Stack gap={4} maw={520}>
      <Group gap="xs" wrap="wrap">
        <Badge variant="light">{stateLabels[panel.state] ?? panel.state}</Badge>
        {panel.currentAction && (
          <Text size="sm" c="dimmed">
            Текущий шаг: {panel.currentAction}
          </Text>
        )}
      </Group>
      <Text size="sm">{assignee ? `Исполнитель: ${assignee}` : "Исполнитель не назначен"}</Text>
      {panel.buttons.length > 0 && (
        <Group gap="xs" wrap="wrap">
          {panel.buttons.map((button) => (
            <Button
              key={button.action}
              size="xs"
              variant="light"
              disabled={!button.enabled}
              onClick={() => {
                setNotice(null);
                setSelected(button);
              }}
            >
              {button.label}
            </Button>
          ))}
        </Group>
      )}
      {panel.blockers.length > 0 && (
        <Stack gap={2}>
          <Text size="sm" fw={500}>
            Что мешает:
          </Text>
          {panel.blockers.map((blocker, index) => (
            <Text key={blocker.id ?? `${blocker.kind}-${index}`} size="sm" c="dimmed">
              {blocker.title}
            </Text>
          ))}
        </Stack>
      )}
      {notice && (
        <Alert color="green" py="xs" px="sm">
          <Text size="sm">{notice}</Text>
        </Alert>
      )}
      <PanelActionDialog
        key={selected?.action ?? "none"}
        articleId={articleId}
        button={selected}
        opened={selected !== null}
        onClose={() => setSelected(null)}
        onSuccess={() => {
          setSelected(null);
          setNotice("Действие выполнено");
        }}
        flush={flush}
      />
    </Stack>
  );
}
