// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Group,
  Loader,
  Stack,
  Table,
  Text,
  Title,
} from "@mantine/core";
import { useMediaQuery } from "@mantine/hooks";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { GlossaryDecisionCard } from "../glossary/GlossaryDecisionCard";
import { labelDictionaryEntryStatus } from "../glossary/glossaryLabels";
import { countGlossaryFindings } from "../glossary/glossaryOccurrences";
import { pickGlossaryDictionary } from "../glossary/pickGlossaryDictionary";

type DictionaryEntry = components["schemas"]["DictionaryEntry"];

const NARROW_MEDIA = "(max-width: 48em)";

function formatOccurrences(count: number | null): string {
  if (count == null) return "—";
  return String(count);
}

export function GlossaryWorkspacePage() {
  const { officeId = "" } = useParams<{ officeId: string }>();
  const [searchParams, setSearchParams] = useSearchParams();
  const entryId = searchParams.get("entryId") ?? undefined;
  const articleId = searchParams.get("articleId") ?? undefined;
  const narrow = useMediaQuery(NARROW_MEDIA);

  const dictionariesQuery = useQuery({
    queryKey: queryKeys.officeDictionaries(officeId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/dictionaries", {
          params: { path: { id: officeId } },
        }),
      ),
    enabled: !!officeId,
  });

  const glossaryDictionary = pickGlossaryDictionary(dictionariesQuery.data);
  const dictionaryId = glossaryDictionary?.id;

  const entriesQuery = useQuery({
    queryKey: queryKeys.dictionaryEntries(officeId, dictionaryId ?? ""),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/dictionaries/{d}/entries", {
          params: { path: { id: officeId, d: dictionaryId! } },
        }),
      ),
    enabled: !!officeId && !!dictionaryId,
  });

  const findingsQuery = useQuery({
    queryKey: queryKeys.findingsAll(articleId ?? ""),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/findings", {
          params: { path: { id: articleId! } },
        }),
      ),
    enabled: !!articleId,
  });

  const entries = entriesQuery.data ?? [];

  function selectEntry(id: string) {
    const next = new URLSearchParams(searchParams);
    next.set("entryId", id);
    setSearchParams(next);
  }

  const table = (
    <Table highlightOnHover>
      <Table.Thead>
        <Table.Tr>
          <Table.Th>Термин</Table.Th>
          <Table.Th>Утверждённый вариант</Table.Th>
          <Table.Th>Статус</Table.Th>
          <Table.Th>Вхождения</Table.Th>
        </Table.Tr>
      </Table.Thead>
      <Table.Tbody>
        {entries.map((entry: DictionaryEntry) => {
          const occurrences =
            articleId && findingsQuery.data
              ? countGlossaryFindings(entry.id!, findingsQuery.data)
              : null;
          return (
            <Table.Tr
              key={entry.id}
              onClick={() => selectEntry(entry.id!)}
              style={{
                cursor: "pointer",
                background: entryId === entry.id ? "var(--mantine-color-blue-light)" : undefined,
              }}
            >
              <Table.Td>{entry.term}</Table.Td>
              <Table.Td>{entry.preferred?.trim() || "—"}</Table.Td>
              <Table.Td>{labelDictionaryEntryStatus(entry.status)}</Table.Td>
              <Table.Td>{formatOccurrences(occurrences)}</Table.Td>
            </Table.Tr>
          );
        })}
      </Table.Tbody>
    </Table>
  );

  const panel = entryId ? (
    <GlossaryDecisionCard entryId={entryId} articleId={articleId} />
  ) : (
    <Text c="dimmed" size="sm">
      Выберите термин в таблице
    </Text>
  );

  return (
    <Stack gap="md">
      <Group justify="space-between">
        <Title order={2}>Глоссарий</Title>
        <Group gap="md">
          <Anchor component={Link} to={`/offices/${officeId}/glossary/journal`} size="sm">
            Журнал решений
          </Anchor>
          {articleId ? (
            <Anchor component={Link} to={`/articles/${articleId}`} size="sm">
              К материалу
            </Anchor>
          ) : null}
        </Group>
      </Group>

      {dictionariesQuery.isPending || entriesQuery.isPending ? (
        <Loader aria-label="Загрузка" />
      ) : null}

      {!glossaryDictionary ? (
        <Alert color="yellow" title="Нет справочника">
          Справочник глоссария для этой редакции не найден.
        </Alert>
      ) : entriesQuery.isError ? (
        <Alert color="red" title="Ошибка">
          Не удалось загрузить термины
        </Alert>
      ) : narrow ? (
        <Stack gap="md">
          {table}
          {panel}
        </Stack>
      ) : (
        <Group align="flex-start" gap="md" wrap="nowrap">
          <div style={{ flex: 1, minWidth: 0 }}>{table}</div>
          <div style={{ width: 360, flexShrink: 0 }}>{panel}</div>
        </Group>
      )}
    </Stack>
  );
}