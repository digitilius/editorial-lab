// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Center, Group, Loader, Stack, Tabs, Text, Title } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useLocation, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { ActionPanelHeader } from "../articles/ActionPanelHeader";
import { CommitVersionButton } from "../articles/CommitVersionButton";
import { DraftSaveStatus } from "../articles/DraftSaveStatus";
import { getDraft, useDraftAutosave, type Draft } from "../articles/useDraftAutosave";
import { VersionsPanel } from "../articles/VersionsPanel";
import { ArticleEditor } from "../editor/ArticleEditor";

interface ArticleLocationState {
  importWarnings?: string[];
}

function ArticleWorkspace({
  articleId,
  article,
  initialDraft,
  warnings,
}: {
  articleId: string;
  article: components["schemas"]["Article"];
  initialDraft: Draft;
  warnings: string[];
}) {
  const autosave = useDraftAutosave({ articleId, initialDraft, editable: article.canEdit });

  return (
    <Stack gap="md" maw={960}>
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <div>
          <Title order={2}>{article.title}</Title>
          <Text c="dimmed">{article.office.name}</Text>
        </div>
        <Group gap="md" align="flex-start" wrap="wrap">
          <ActionPanelHeader
            articleId={articleId}
            flush={article.canEdit ? autosave.flush : undefined}
          />
          {article.canEdit && <CommitVersionButton articleId={articleId} flush={autosave.flush} />}
        </Group>
      </Group>
      {warnings.length > 0 && (
        <Alert color="yellow" title="Предупреждения импорта">
          <Stack gap={4}>
            {warnings.map((warning, index) => (
              <Text key={`${index}-${warning}`} size="sm">
                {warning}
              </Text>
            ))}
          </Stack>
        </Alert>
      )}
      <Tabs defaultValue="text" keepMounted>
        <Tabs.List>
          <Tabs.Tab value="text">Текст</Tabs.Tab>
          <Tabs.Tab value="versions">Версии</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="text" pt="md">
          <Stack gap="md">
            <DraftSaveStatus
              state={autosave.state}
              onRetry={autosave.retry}
              onReload={autosave.reloadServer}
              onOverwrite={autosave.overwriteLocal}
            />
            <ArticleEditor
              key={autosave.editorSession}
              articleId={articleId}
              doc={autosave.editorDraft.doc}
              editable={article.canEdit}
              onChange={autosave.onChange}
              onMappingError={autosave.onMappingError}
            />
          </Stack>
        </Tabs.Panel>
        <Tabs.Panel value="versions" pt="md">
          <VersionsPanel articleId={articleId} />
        </Tabs.Panel>
      </Tabs>
    </Stack>
  );
}

export function ArticlePage() {
  const { id = "" } = useParams<{ id: string }>();
  const location = useLocation();
  const state = location.state as ArticleLocationState | null;
  const warnings = state?.importWarnings?.filter((warning) => warning.trim().length > 0) ?? [];

  const articleQuery = useQuery({
    queryKey: ["article", id],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}", {
          params: { path: { id } },
        }),
      ),
  });
  const draftQuery = useQuery({
    queryKey: ["draft", id],
    queryFn: () => getDraft(id),
  });

  const error = articleQuery.error ?? draftQuery.error;
  if (error) {
    return (
      <Alert color="red" title="Не удалось загрузить материал" maw={760}>
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{error instanceof ApiError ? error.message : "Попробуйте ещё раз."}</Text>
          <Button
            onClick={() => {
              void articleQuery.refetch();
              void draftQuery.refetch();
            }}
          >
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  if (articleQuery.isPending || draftQuery.isPending || !articleQuery.data || !draftQuery.data) {
    return (
      <Center mih={200}>
        <Loader aria-label="Загрузка материала" />
      </Center>
    );
  }

  return (
    <ArticleWorkspace
      key={id}
      articleId={id}
      article={articleQuery.data}
      initialDraft={draftQuery.data}
      warnings={warnings}
    />
  );
}
