// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Breadcrumbs,
  Loader,
  Stack,
  Table,
  Text,
  Title,
} from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { labelGlossaryDecision } from "../glossary/glossaryLabels";
import { pickGlossaryDictionary } from "../glossary/pickGlossaryDictionary";

type GlossaryDecision = components["schemas"]["GlossaryDecision"];

function shortId(id: string): string {
  return id.slice(0, 8);
}

function formatDate(iso: string): string {
  try {
    return new Date(iso).toLocaleString("ru-RU");
  } catch {
    return iso;
  }
}

export function GlossaryJournalPage() {
  const { officeId = "" } = useParams<{ officeId: string }>();
  const [searchParams] = useSearchParams();
  const filterEntryId = searchParams.get("entryId") ?? undefined;
  const filterArticleId = searchParams.get("articleId") ?? undefined;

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

  const entriesQuery = useQuery({
    queryKey: queryKeys.dictionaryEntries(officeId, glossaryDictionary?.id ?? ""),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/dictionaries/{d}/entries", {
          params: { path: { id: officeId, d: glossaryDictionary!.id! } },
        }),
      ),
    enabled: !!officeId && !!glossaryDictionary?.id,
  });

  const decisionsQuery = useQuery({
    queryKey: queryKeys.glossaryDecisions(officeId, {
      entryId: filterEntryId,
      articleId: filterArticleId,
    }),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/glossary-decisions", {
          params: {
            path: { id: officeId },
            query: {
              entryId: filterEntryId,
              articleId: filterArticleId,
            },
          },
        }),
      ),
    enabled: !!officeId,
  });

  const termByEntryId = new Map<string, string>();
  for (const entry of entriesQuery.data ?? []) {
    if (entry.id) termByEntryId.set(entry.id, entry.term);
  }

  const decisions = decisionsQuery.data ?? [];

  return (
    <Stack gap="md">
      <Breadcrumbs>
        <Anchor component={Link} to={`/offices/${officeId}/glossary`} size="sm">
          Глоссарий
        </Anchor>
        <Text size="sm">Журнал решений</Text>
      </Breadcrumbs>
      <Title order={2}>Журнал решений</Title>

      {decisionsQuery.isPending ? <Loader aria-label="Загрузка" /> : null}
      {decisionsQuery.isError ? (
        <Alert color="red" title="Ошибка">
          Не удалось загрузить журнал
        </Alert>
      ) : decisions.length === 0 ? (
        <Text c="dimmed">Записей пока нет</Text>
      ) : (
        <Table>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>Дата</Table.Th>
              <Table.Th>Термин</Table.Th>
              <Table.Th>Решение</Table.Th>
              <Table.Th>Обоснование</Table.Th>
              <Table.Th>Кто решил</Table.Th>
              <Table.Th>Материал</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {decisions.map((row: GlossaryDecision) => (
              <Table.Tr key={row.id}>
                <Table.Td>{formatDate(row.decidedAt)}</Table.Td>
                <Table.Td>
                  {termByEntryId.get(row.entryId) ?? shortId(row.entryId)}
                </Table.Td>
                <Table.Td>{labelGlossaryDecision(row.decision)}</Table.Td>
                <Table.Td>{row.rationale?.trim() || "—"}</Table.Td>
                <Table.Td>{row.decidedBy?.fullName ?? "—"}</Table.Td>
                <Table.Td>
                  {row.articleId ? (
                    <Anchor component={Link} to={`/articles/${row.articleId}`} size="sm">
                      Материал
                    </Anchor>
                  ) : (
                    "—"
                  )}
                </Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      )}
    </Stack>
  );
}