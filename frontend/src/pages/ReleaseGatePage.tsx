// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Button,
  Checkbox,
  Grid,
  Group,
  Loader,
  Stack,
  Text,
  Textarea,
  TextInput,
  Title,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useEffect, useState } from "react";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { isTranslationArticle } from "../articles/isTranslationArticle";
import { isEditorInOffice } from "../digests/officeAccess";
import { useMe } from "../auth";
import { isSoloMode } from "../office/workMode";
import { PublicationStandardsCard } from "../release/PublicationStandardsCard";
import { ReleaseGateFooter } from "../release/ReleaseGateFooter";
import { ReleasePreviewPanel } from "../release/ReleasePreviewPanel";
import { useReleaseGate, type ReleaseGate } from "../release/useReleaseGate";

type ArticlePublication = components["schemas"]["ArticlePublication"];

function formatProofreadSubtitle(
  version: number,
  completedAt: string | null | undefined,
  editorName: string | null | undefined,
): string {
  const parts = [`Версия ${version}`];
  if (completedAt) {
    try {
      parts.push(
        `вычитка завершена ${new Date(completedAt).toLocaleString("ru-RU")}${
          editorName ? ` (${editorName})` : ""
        }`,
      );
    } catch {
      parts.push("вычитка завершена");
    }
  }
  parts.push("публикация выполняется ИИ-ассистентом после решения");
  return parts.join(" · ");
}

export function ReleaseGatePage() {
  const { id: articleId = "" } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { data: me } = useMe();
  const gateQuery = useReleaseGate(articleId);
  const articleQuery = useQuery({
    queryKey: queryKeys.article(articleId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}", {
          params: { path: { id: articleId } },
        }),
      ),
    enabled: !!articleId,
  });

  const gate = gateQuery.data;
  const article = articleQuery.data;
  const officeId = article?.office?.id;
  const soloMode = isSoloMode(me, officeId);
  const canEditPublication =
    !soloMode && officeId != null && isEditorInOffice(me, officeId);

  const [draft, setDraft] = useState<ArticlePublication | null>(null);
  // Raw text of the list editors so that a trailing newline can be typed.
  const [categoriesText, setCategoriesText] = useState<string | null>(null);
  const [tagsText, setTagsText] = useState<string | null>(null);
  const [dateText, setDateText] = useState<string | null>(null);
  const [saveError, setSaveError] = useState<string | null>(null);

  useEffect(() => {
    if (article && !isTranslationArticle(article)) {
      void navigate(`/articles/${articleId}`, { replace: true });
    }
  }, [article, articleId, navigate]);

  const saveMutation = useMutation({
    mutationFn: async (body: ArticlePublication) =>
      unwrap(
        await apiClient.PUT("/articles/{id}/publication", {
          params: { path: { id: articleId } },
          body,
        }),
      ),
    onSuccess: () => {
      setDraft(null);
      setCategoriesText(null);
      setTagsText(null);
      setDateText(null);
      setSaveError(null);
      void queryClient.invalidateQueries({ queryKey: queryKeys.releaseGate(articleId) });
      void queryClient.invalidateQueries({ queryKey: queryKeys.articlePublication(articleId) });
    },
  });

  const publicationForm = draft ?? gate?.publication ?? null;

  const splitLines = (text: string) =>
    text
      .split("\n")
      .map((line) => line.trim())
      .filter(Boolean);

  const savePublication = () => {
    if (!publicationForm) return;
    const body: ArticlePublication = { ...publicationForm };
    if (categoriesText !== null) body.categories = splitLines(categoriesText);
    if (tagsText !== null) body.tags = splitLines(tagsText);
    if (dateText !== null) {
      if (dateText === "") {
        body.originalPublishedAt = null;
      } else {
        const parsed = new Date(`${dateText}T00:00:00Z`);
        if (Number.isNaN(parsed.getTime())) {
          setSaveError("Некорректная дата оригинала");
          return;
        }
        body.originalPublishedAt = parsed.toISOString();
      }
    }
    setSaveError(null);
    saveMutation.mutate(body);
  };

  if (gateQuery.isPending || articleQuery.isPending) {
    return <Loader aria-label="Загрузка" />;
  }

  if (gateQuery.isError || !gate || !article) {
    return (
      <Alert color="red" title="Ошибка">
        Не удалось загрузить шлюз выпуска
      </Alert>
    );
  }

  const editorName = gate.proofreadEditor?.fullName ?? null;

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-start">
        <Stack gap={4}>
          <Title order={2}>Шлюз выпуска: {gate.title}</Title>
          <Text size="sm" c="dimmed">
            {formatProofreadSubtitle(gate.textVersionNumber, gate.proofreadCompletedAt, editorName)}
          </Text>
        </Stack>
        <Anchor component={Link} to="/" size="sm">
          Мои задачи
        </Anchor>
      </Group>

      <Grid>
        <Grid.Col span={{ base: 12, md: 5 }}>
          <Stack gap="md">
            <PublicationStandardsCard checklist={gate.checklist} />
            {canEditPublication && publicationForm ? (
              <Stack gap="xs">
                <Title order={5}>Метаданные публикации</Title>
                <Textarea
                  label="Атрибуция"
                  value={publicationForm.attribution ?? ""}
                  onChange={(e) =>
                    setDraft({ ...publicationForm, attribution: e.currentTarget.value })
                  }
                  minRows={3}
                  autosize
                />
                <TextInput
                  label="Дата оригинала"
                  type="date"
                  value={
                    dateText ??
                    (publicationForm.originalPublishedAt
                      ? publicationForm.originalPublishedAt.slice(0, 10)
                      : "")
                  }
                  onChange={(e) => setDateText(e.currentTarget.value)}
                />
                <Textarea
                  label="От редактора"
                  value={publicationForm.editorNote ?? ""}
                  onChange={(e) =>
                    setDraft({ ...publicationForm, editorNote: e.currentTarget.value })
                  }
                  minRows={2}
                  autosize
                />
                <Textarea
                  label="Рубрики (по одной в строке)"
                  value={(publicationForm.categories ?? []).join("\n")}
                  onChange={(e) =>
                    setDraft({
                      ...publicationForm,
                      categories: e.currentTarget.value
                        .split("\n")
                        .map((s) => s.trim())
                        .filter(Boolean),
                    })
                  }
                  minRows={3}
                  autosize
                />
                <Textarea
                  label="Метки (по одной в строке)"
                  value={(publicationForm.tags ?? []).join("\n")}
                  onChange={(e) =>
                    setDraft({
                      ...publicationForm,
                      tags: e.currentTarget.value
                        .split("\n")
                        .map((s) => s.trim())
                        .filter(Boolean),
                    })
                  }
                  minRows={2}
                  autosize
                />
                <Checkbox
                  label="Декларация об использовании ИИ"
                  checked={!!publicationForm.aiDisclosure}
                  onChange={(e) =>
                    setDraft({ ...publicationForm, aiDisclosure: e.currentTarget.checked })
                  }
                />
                {(saveError || saveMutation.isError) && (
                  <Alert color="red" py="xs" px="sm">
                    {saveError ?? "Не удалось сохранить метаданные"}
                  </Alert>
                )}
                {saveMutation.isSuccess && !draft && categoriesText === null && tagsText === null && dateText === null && (
                  <Text size="sm" c="green">
                    Метаданные сохранены
                  </Text>
                )}
                <Button loading={saveMutation.isPending} onClick={savePublication}>
                  Сохранить метаданные
                </Button>
              </Stack>
            ) : (
              <Text size="sm" c="dimmed">
                Редактирование метаданных доступно редакторам редакции.
              </Text>
            )}
          </Stack>
        </Grid.Col>
        <Grid.Col span={{ base: 12, md: 7 }}>
          <ReleasePreviewPanel preview={gate.preview as ReleaseGate["preview"]} />
        </Grid.Col>
      </Grid>

      {!soloMode ? (
        <ReleaseGateFooter
          articleId={articleId}
          mandatoryOpenFindingsCount={gate.mandatoryOpenFindingsCount}
          standardsBlockingCount={gate.checklist.blockingCount}
        />
      ) : null}
    </Stack>
  );
}