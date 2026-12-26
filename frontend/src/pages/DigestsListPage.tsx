// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Badge,
  Button,
  Group,
  Loader,
  Select,
  Stack,
  Table,
  Text,
  Title,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import { digestErrorMessage } from "../digests/digestErrorMessage";
import {
  digestStatusColor,
  digestStatusLabel,
  formatCreatedAt,
  formatDigestPeriod,
} from "../digests/digestLabels";
import { isEditorInOffice } from "../digests/officeAccess";
import { useMe } from "../auth";
import type { components } from "../api/schema";

type DigestSummary = components["schemas"]["DigestSummary"];
type DigestStatus = components["schemas"]["DigestStatus"];
type Membership = components["schemas"]["Membership"];

function officeSelectOptions(memberships: Membership[] | undefined) {
  const options: { value: string; label: string }[] = [];
  const seen = new Set<string>();
  for (const m of memberships ?? []) {
    if (m.active === false) continue;
    if (seen.has(m.office.id)) continue;
    seen.add(m.office.id);
    options.push({ value: m.office.id, label: m.office.name });
  }
  return options;
}

export function DigestsListPage() {
  const { officeId = "" } = useParams<{ officeId: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { data: me, isPending: mePending } = useMe();
  const offices = officeSelectOptions(me?.memberships);
  const noOffices = offices.length === 0;
  const canStart = isEditorInOffice(me, officeId);

  const [startError, setStartError] = useState<string | null>(null);

  const listQuery = useQuery({
    queryKey: queryKeys.digestsList(officeId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/digests", {
          params: { path: { id: officeId } },
        }),
      ),
    enabled: !!officeId && !noOffices,
  });

  const startMutation = useMutation({
    mutationFn: async () =>
      unwrap(
        await apiClient.POST("/offices/{id}/digests", {
          params: { path: { id: officeId } },
          body: {},
        }),
      ),
    onSuccess: (summary: DigestSummary) => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.digestsList(officeId) });
      navigate(`/offices/${officeId}/digests/${summary.id}`);
    },
    onError: (error) => {
      setStartError(digestErrorMessage(error, "start"));
    },
  });

  function onOfficeChange(value: string | null) {
    if (value) navigate(`/offices/${value}/digests`);
  }

  if (mePending) {
    return (
      <Stack gap="md">
        <Title order={2}>Дайджесты</Title>
        <Loader aria-label="Загрузка" />
      </Stack>
    );
  }

  if (noOffices) {
    return (
      <Stack gap="md">
        <Title order={2}>Дайджесты</Title>
        <Alert color="yellow" title="Нет доступных редакций">
          У вас нет активного членства ни в одной редакции.
        </Alert>
      </Stack>
    );
  }

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-end">
        <Title order={2}>Дайджесты</Title>
        {canStart ? (
          <Button loading={startMutation.isPending} onClick={() => {
            setStartError(null);
            startMutation.mutate();
          }}>
            Собрать дайджест
          </Button>
        ) : null}
      </Group>

      <Select
        label="Редакция"
        data={offices}
        value={officeId}
        onChange={onOfficeChange}
        w={280}
      />

      {startError ? (
        <Alert color="red" title="Не удалось запустить дайджест">
          {startError}
        </Alert>
      ) : null}

      {listQuery.isPending && <Loader aria-label="Загрузка" />}

      {listQuery.isError && (
        <Alert color="red" title="Не удалось загрузить дайджесты">
          <Stack gap="xs" align="flex-start">
            <Text size="sm">{digestErrorMessage(listQuery.error, "list")}</Text>
            <Button size="xs" variant="light" onClick={() => void listQuery.refetch()}>
              Повторить
            </Button>
          </Stack>
        </Alert>
      )}

      {listQuery.isSuccess && listQuery.data.length === 0 && (
        <Text c="dimmed">Дайджестов нет</Text>
      )}

      {listQuery.isSuccess && listQuery.data.length > 0 && (
        <Table striped highlightOnHover>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>Период</Table.Th>
              <Table.Th>Создан</Table.Th>
              <Table.Th>Статус</Table.Th>
              <Table.Th />
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {listQuery.data.map((row) => {
              const status = row.status as DigestStatus | undefined;
              return (
                <Table.Tr key={row.id}>
                  <Table.Td>{formatDigestPeriod(row.periodStart, row.periodEnd)}</Table.Td>
                  <Table.Td>{formatCreatedAt(row.createdAt)}</Table.Td>
                  <Table.Td>
                    {status ? (
                      <Badge color={digestStatusColor[status]} variant="light">
                        {digestStatusLabel[status]}
                      </Badge>
                    ) : (
                      "—"
                    )}
                  </Table.Td>
                  <Table.Td>
                    <Anchor
                      component={Link}
                      to={`/offices/${officeId}/digests/${row.id}`}
                    >
                      Открыть
                    </Anchor>
                  </Table.Td>
                </Table.Tr>
              );
            })}
          </Table.Tbody>
        </Table>
      )}
    </Stack>
  );
}