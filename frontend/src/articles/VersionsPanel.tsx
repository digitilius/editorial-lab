// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Badge,
  Button,
  Center,
  Group,
  Loader,
  Paper,
  Select,
  Stack,
  Text,
  Title,
} from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useState } from "react";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { ArticleEditor } from "../editor/ArticleEditor";
import { VersionDiffView } from "./VersionDiffView";

type VersionSummary = components["schemas"]["TextVersionSummary"];

const reasonLabels: Record<string, string> = {
  manual: "вручную",
  handover: "при передаче",
};

const authorKindLabels: Record<string, string> = {
  human: "человек",
  agent: "агент",
};

function formatDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("ru-RU", { dateStyle: "medium", timeStyle: "short" });
}

function VersionMeta({ version }: { version: VersionSummary }) {
  return (
    <Stack gap={2}>
      <Group gap="xs" align="center">
        <Text fw={500}>Версия {version.number}</Text>
        {version.authorKind === "agent" ? (
          <Badge
            variant="light"
            color="violet"
            data-testid={`version-agent-badge-${version.number}`}
          >
            Агент
          </Badge>
        ) : null}
      </Group>
      <Text size="sm" c="dimmed">
        {formatDate(version.createdAt)}
        {" · "}
        {reasonLabels[version.reason] ?? version.reason}
        {" · "}
        {authorKindLabels[version.authorKind] ?? version.authorKind}
      </Text>
      {version.model ? (
        <Text size="xs" c="dimmed">
          Модель: {version.model}
        </Text>
      ) : null}
      {version.committedBy?.fullName && (
        <Text size="sm">Автор: {version.committedBy.fullName}</Text>
      )}
      {version.reason === "handover" && version.handoverFrom && version.handoverTo && (
        <Text size="sm">
          {version.handoverFrom.fullName} → {version.handoverTo.fullName}
        </Text>
      )}
      {version.comment && <Text size="sm">{version.comment}</Text>}
    </Stack>
  );
}

function VersionDetails({
  articleId,
  versionId,
  onClose,
}: {
  articleId: string;
  versionId: string;
  onClose: () => void;
}) {
  const versionQuery = useQuery({
    queryKey: ["version", versionId],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/versions/{id}", {
          params: { path: { id: versionId } },
        }),
      ),
  });

  if (versionQuery.isPending) {
    return (
      <Center mih={120}>
        <Loader aria-label="Загрузка версии" />
      </Center>
    );
  }
  if (versionQuery.error || !versionQuery.data) {
    const message =
      versionQuery.error instanceof ApiError
        ? versionQuery.error.message
        : "Не удалось загрузить версию.";
    return (
      <Alert color="red" title="Не удалось загрузить версию">
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{message}</Text>
          <Button size="xs" variant="light" onClick={() => void versionQuery.refetch()}>
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  const version = versionQuery.data;
  return (
    <Stack gap="sm">
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <div>
          <Title order={4}>Версия {version.number} (только чтение)</Title>
          <Text size="sm" c="dimmed">
            {formatDate(version.createdAt)}
          </Text>
        </div>
        <Button variant="default" size="xs" onClick={onClose}>
          Закрыть
        </Button>
      </Group>
      <ArticleEditor key={version.id} articleId={articleId} doc={version.doc} editable={false} />
    </Stack>
  );
}

export function VersionsPanel({ articleId }: { articleId: string }) {
  const [selectedVersionId, setSelectedVersionId] = useState<string | null>(null);
  const [fromId, setFromId] = useState<string | null>(null);
  const [toId, setToId] = useState<string | null>(null);
  const [comparePair, setComparePair] = useState<{ from: string; to: string } | null>(null);
  const versionsQuery = useQuery({
    queryKey: ["versions", articleId],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/versions", {
          params: { path: { id: articleId } },
        }),
      ),
  });

  if (versionsQuery.isPending) {
    return (
      <Center mih={120}>
        <Loader aria-label="Загрузка версий" />
      </Center>
    );
  }
  if (versionsQuery.error) {
    const message =
      versionsQuery.error instanceof ApiError
        ? versionsQuery.error.message
        : "Не удалось загрузить версии.";
    return (
      <Alert color="red" title="Не удалось загрузить версии">
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{message}</Text>
          <Button size="xs" variant="light" onClick={() => void versionsQuery.refetch()}>
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  const versions = [...(versionsQuery.data ?? [])].sort((a, b) => b.number - a.number);
  const options = versions.map((version) => ({
    value: version.id,
    label: `Версия ${version.number}`,
  }));
  // Defaults: previous (older) and latest (newest). versions are sorted desc.
  const defaultTo = versions[0]?.id ?? null;
  const defaultFrom = versions[1]?.id ?? versions[0]?.id ?? null;
  const effectiveFrom = fromId ?? defaultFrom;
  const effectiveTo = toId ?? defaultTo;
  const canCompare =
    versions.length >= 2 &&
    effectiveFrom != null &&
    effectiveTo != null &&
    effectiveFrom !== effectiveTo;

  return (
    <Stack gap="md">
      {versions.length === 0 ? (
        <Text c="dimmed">Версий пока нет</Text>
      ) : (
        <Stack gap="sm">
          {versions.map((version) => (
            <Paper key={version.id} withBorder p="sm">
              <Group justify="space-between" align="flex-start" wrap="wrap">
                <VersionMeta version={version} />
                <Button size="xs" variant="light" onClick={() => setSelectedVersionId(version.id)}>
                  Открыть
                </Button>
              </Group>
            </Paper>
          ))}
        </Stack>
      )}
      {versions.length >= 2 && (
        <Paper withBorder p="md">
          <Stack gap="sm">
            <Title order={4}>Сравнить версии</Title>
            <Group align="flex-end" wrap="wrap">
              <Select
                label="Было"
                data={options}
                value={effectiveFrom}
                onChange={(value) => {
                  setFromId(value);
                  setComparePair(null);
                }}
                w={220}
              />
              <Select
                label="Стало"
                data={options}
                value={effectiveTo}
                onChange={(value) => {
                  setToId(value);
                  setComparePair(null);
                }}
                w={220}
              />
              <Button
                onClick={() => {
                  if (effectiveFrom && effectiveTo) {
                    setComparePair({ from: effectiveFrom, to: effectiveTo });
                  }
                }}
                disabled={!canCompare}
              >
                Сравнить
              </Button>
            </Group>
            {comparePair && (
              <VersionDiffView
                fromId={comparePair.from}
                toId={comparePair.to}
                onClose={() => setComparePair(null)}
              />
            )}
          </Stack>
        </Paper>
      )}
      {selectedVersionId && (
        <Paper withBorder p="md">
          <VersionDetails
            articleId={articleId}
            versionId={selectedVersionId}
            onClose={() => setSelectedVersionId(null)}
          />
        </Paper>
      )}
    </Stack>
  );
}
