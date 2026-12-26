// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Anchor, Badge, Group, Loader, Stack, Table, Text, Title } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { GlossaryDecisionCard } from "../glossary/GlossaryDecisionCard";
import { labelDictionaryEntryStatus, labelGlossaryDecision } from "../glossary/glossaryLabels";
import { useGlossaryEntryDetail } from "../glossary/useGlossaryEntryDetail";

type GlossaryDecision = components["schemas"]["GlossaryDecision"];

function formatDate(iso: string): string {
  try {
    return new Date(iso).toLocaleString("ru-RU");
  } catch {
    return iso;
  }
}

export function GlossaryEntryReviewPage() {
  const { entryId = "" } = useParams<{ entryId: string }>();
  const detailQuery = useGlossaryEntryDetail(entryId);
  const detail = detailQuery.data;

  const journalQuery = useQuery({
    queryKey: queryKeys.glossaryDecisions(detail?.officeId ?? "", { entryId }),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/glossary-decisions", {
          params: {
            path: { id: detail!.officeId },
            query: { entryId },
          },
        }),
      ),
    enabled: !!detail?.officeId && !!entryId,
  });

  if (detailQuery.isPending) {
    return <Loader aria-label="Загрузка" />;
  }

  if (detailQuery.isError || !detail) {
    return (
      <Alert color="red" title="Ошибка">
        Не удалось загрузить термин
      </Alert>
    );
  }

  const entry = detail.entry;
  const decisions = journalQuery.data ?? [];

  return (
    <Stack gap="md" maw={720}>
      <Group justify="space-between">
        <Group gap="sm">
          <Title order={2}>{entry.term}</Title>
          <Badge variant="light">{labelDictionaryEntryStatus(entry.status)}</Badge>
        </Group>
        <Anchor component={Link} to={`/offices/${detail.officeId}/glossary?entryId=${entryId}`} size="sm">
          К глоссарию
        </Anchor>
      </Group>

      {entry.variants?.length ? (
        <Text size="sm">Варианты: {entry.variants.join(", ")}</Text>
      ) : null}

      <GlossaryDecisionCard entryId={entryId} />

      <Stack gap="xs">
        <Title order={4}>Журнал по термину</Title>
        {journalQuery.isPending ? <Loader size="sm" /> : null}
        {decisions.length === 0 ? (
          <Text size="sm" c="dimmed">
            Записей пока нет
          </Text>
        ) : (
          <Table>
            <Table.Thead>
              <Table.Tr>
                <Table.Th>Дата</Table.Th>
                <Table.Th>Решение</Table.Th>
                <Table.Th>Обоснование</Table.Th>
              </Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {decisions.map((row: GlossaryDecision) => (
                <Table.Tr key={row.id}>
                  <Table.Td>{formatDate(row.decidedAt)}</Table.Td>
                  <Table.Td>{labelGlossaryDecision(row.decision)}</Table.Td>
                  <Table.Td>{row.rationale?.trim() || "—"}</Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
        )}
      </Stack>
    </Stack>
  );
}