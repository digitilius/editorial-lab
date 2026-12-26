// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Badge, Button, Group, Loader, Stack, Text, Title } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useMemo } from "react";

import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import { translationModeLabel } from "../digests/digestLabels";
import { listSources, type SourceDocument } from "./sourcesApi";
import "./TranslationOriginalColumn.css";

const POLL_INTERVAL_MS = 5000;
const MAX_POLL_ATTEMPTS = 12;

function pickOriginalSource(sources: readonly SourceDocument[]): SourceDocument | undefined {
  return sources.find((source) => source.kind === "url") ?? sources[0];
}

function originalBodyText(source: SourceDocument | undefined): string {
  if (!source) return "";
  if (source.text && source.text.length > 0) return source.text;
  return source.textPreview ?? "";
}

function shouldPollForOriginalText(source: SourceDocument | undefined): boolean {
  return source?.kind === "url" && !(source.text && source.text.length > 0);
}

export function TranslationOriginalColumn({
  articleId,
  translationMode,
  onHide,
}: {
  articleId: string;
  translationMode: NonNullable<components["schemas"]["Article"]["translationMode"]>;
  onHide: () => void;
}) {
  const sourcesQuery = useQuery({
    queryKey: queryKeys.sourcesAll(articleId),
    queryFn: () => listSources(articleId),
    refetchInterval: (query) => {
      const source = pickOriginalSource(query.state.data ?? []);
      if (!shouldPollForOriginalText(source)) {
        return false;
      }
      // Count completed fetches, not evaluations of this callback.
      if (query.state.dataUpdateCount > MAX_POLL_ATTEMPTS) {
        return false;
      }
      return POLL_INTERVAL_MS;
    },
  });

  const source = useMemo(
    () => pickOriginalSource(sourcesQuery.data ?? []),
    [sourcesQuery.data],
  );

  const bodyText = originalBodyText(source);
  const modeLabel = translationModeLabel[translationMode];
  const originalUrl = source?.kind === "url" && source.url ? source.url : null;

  return (
    <Stack
      gap="sm"
      className="translation-original-column"
      data-testid="translation-original-column"
      miw={0}
      flex="0 1 22rem"
    >
      <Group justify="space-between" align="flex-start" wrap="nowrap" gap="xs">
        <div>
          <Title order={4}>Оригинал</Title>
          <Badge variant="light" mt={4}>
            {modeLabel}
          </Badge>
        </div>
        <Button
          size="compact-xs"
          variant="subtle"
          data-testid="translation-original-toggle"
          onClick={onHide}
        >
          Скрыть оригинал
        </Button>
      </Group>

      {originalUrl ? (
        <Text
          component="a"
          href={originalUrl}
          target="_blank"
          rel="noopener noreferrer"
          size="sm"
          c="blue"
        >
          Открыть оригинал
        </Text>
      ) : null}

      {sourcesQuery.isPending ? (
        <Group gap="xs">
          <Loader size="sm" aria-label="Загрузка оригинала" />
          <Text size="sm" c="dimmed">
            Загрузка текста оригинала…
          </Text>
        </Group>
      ) : null}

      {sourcesQuery.isError ? (
        <Alert color="red" title="Не удалось загрузить оригинал">
          <Stack gap="xs" align="flex-start">
            <Text size="sm">Остальная страница доступна.</Text>
            <Button size="xs" variant="light" onClick={() => void sourcesQuery.refetch()}>
              Повторить
            </Button>
          </Stack>
        </Alert>
      ) : null}

      {!sourcesQuery.isPending && !sourcesQuery.isError ? (
        <>
          {!source || bodyText.length === 0 ? (
            <Stack gap="xs" align="flex-start">
              <Text size="sm" c="dimmed" data-testid="translation-original-empty">
                Текст оригинала пока не извлечён.
              </Text>
              <Button size="xs" variant="light" onClick={() => void sourcesQuery.refetch()}>
                Обновить
              </Button>
            </Stack>
          ) : (
            <div className="translation-original-column__body">{bodyText}</div>
          )}
        </>
      ) : null}
    </Stack>
  );
}
