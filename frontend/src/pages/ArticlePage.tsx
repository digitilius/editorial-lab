// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Center, Loader, Stack, Text, Title } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useLocation, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import { ArticleEditor } from "../editor/ArticleEditor";

interface ArticleLocationState {
  importWarnings?: string[];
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
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/draft", {
          params: { path: { id } },
        }),
      ),
  });

  const error = articleQuery.error ?? draftQuery.error;
  if (error) {
    return (
      <Alert color="red" title="Не удалось загрузить материал" maw={760}>
        <Stack gap="sm" align="flex-start">
          <Text size="sm">
            {error instanceof ApiError ? error.message : "Попробуйте ещё раз."}
          </Text>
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

  const article = articleQuery.data;
  const draft = draftQuery.data;

  return (
    <Stack gap="md" maw={960}>
      <div>
        <Title order={2}>{article.title}</Title>
        <Text c="dimmed">{article.office.name}</Text>
      </div>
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
      <ArticleEditor articleId={id} doc={draft.doc} editable={article.canEdit} />
    </Stack>
  );
}
