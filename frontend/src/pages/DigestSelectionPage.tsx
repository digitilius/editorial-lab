// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Badge,
  Button,
  Group,
  Loader,
  Stack,
  Text,
  Title,
} from "@mantine/core";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";
import { CompleteSelectionDialog } from "../digests/CompleteSelectionDialog";
import { DigestItemCard } from "../digests/DigestItemCard";
import { digestErrorMessage } from "../digests/digestErrorMessage";
import {
  digestStatusColor,
  digestStatusLabel,
  formatDigestPeriod,
} from "../digests/digestLabels";
import { useDigestItemEdits } from "../digests/useDigestItemEdits";

function saveStatusText(
  status: ReturnType<typeof useDigestItemEdits>["saveState"]["status"],
  hasDirty: boolean,
): string | null {
  if (status === "saving") return "Сохранение…";
  if (status === "error") return null;
  if (hasDirty || status === "pending") return "Есть несохранённые изменения";
  if (status === "saved") return "Сохранено";
  return null;
}

export function DigestSelectionPage() {
  const { officeId = "", digestId = "" } = useParams<{ officeId: string; digestId: string }>();
  const queryClient = useQueryClient();
  const [completeOpen, setCompleteOpen] = useState(false);

  const digestQuery = useQuery({
    queryKey: queryKeys.digest(officeId, digestId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/offices/{id}/digests/{digestId}", {
          params: { path: { id: officeId, digestId } },
        }),
      ),
    enabled: !!officeId && !!digestId,
    refetchInterval: (query) => {
      const data = query.state.data;
      return data?.status === "COLLECTING" ? 10_000 : false;
    },
  });

  const digest = digestQuery.data;
  const status = digest?.status;
  const editable = status === "SELECTION";
  const unknownStatus = status !== "COLLECTING" && status !== "SELECTION" && status !== "COMPLETED";

  const edits = useDigestItemEdits({
    officeId,
    digestId,
    digest,
    enabled: editable,
    onServerDigest: (updated) => {
      queryClient.setQueryData(queryKeys.digest(officeId, digestId), updated);
    },
    onConflict: () => {
      void digestQuery.refetch();
    },
  });

  const saveHint = saveStatusText(edits.saveState.status, edits.hasDirty);

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-start">
        <Stack gap="xs">
          <Title order={2}>Отбор дайджеста</Title>
          {digest ? (
            <Text size="sm" c="dimmed">
              Период: {formatDigestPeriod(digest.periodStart, digest.periodEnd)}
            </Text>
          ) : null}
        </Stack>
        <Button component={Link} to={`/offices/${officeId}/digests`} variant="light">
          К списку
        </Button>
      </Group>

      {digestQuery.isPending && <Loader aria-label="Загрузка" />}

      {digestQuery.isError && (
        <Alert color="red" title="Не удалось загрузить дайджест">
          <Stack gap="xs" align="flex-start">
            <Text size="sm">{digestErrorMessage(digestQuery.error, "get")}</Text>
            <Button size="xs" variant="light" onClick={() => void digestQuery.refetch()}>
              Повторить
            </Button>
          </Stack>
        </Alert>
      )}

      {digestQuery.isSuccess && digest ? (
        <>
          <Group gap="sm">
            {status ? (
              <Badge color={digestStatusColor[status]} variant="light" size="lg">
                {digestStatusLabel[status]}
              </Badge>
            ) : null}
            <Text fw={600}>Выбрано: {edits.selectedCount}</Text>
          </Group>

          {status === "COLLECTING" ? (
            <Alert color="blue" title="Идёт сбор материалов…">
              <Stack gap="xs" align="flex-start">
                <Text size="sm">Материалы появятся здесь после завершения сбора.</Text>
                <Button size="xs" variant="light" onClick={() => void digestQuery.refetch()}>
                  Обновить
                </Button>
              </Stack>
            </Alert>
          ) : null}

          {unknownStatus ? (
            <Alert color="yellow" title="Статус дайджеста">
              <Text size="sm">Редактирование недоступно для текущего состояния.</Text>
            </Alert>
          ) : null}

          {editable ? (
            <Group justify="space-between" align="center">
              <Stack gap={4}>
                {edits.saveState.status === "error" ? (
                  <Text size="sm" c="red" role="alert">
                    {edits.saveState.message}
                  </Text>
                ) : saveHint ? (
                  <Text size="sm" c="dimmed">
                    {saveHint}
                  </Text>
                ) : null}
              </Stack>
              <Group>
                <Button
                  variant="light"
                  disabled={!edits.hasDirty || edits.saving}
                  onClick={edits.saveManual}
                >
                  Сохранить
                </Button>
                <Button onClick={() => setCompleteOpen(true)} disabled={edits.saving}>
                  Завершить отбор и запустить переводы
                </Button>
              </Group>
            </Group>
          ) : null}

          <Stack gap="md">
            {digest.items.map((item) => (
              <DigestItemCard
                key={item.id}
                item={item}
                edit={edits.workingItems.get(item.id)}
                status={status}
                editable={editable}
                onSelectedChange={(value) => edits.setItemSelected(item.id, value)}
                onModeChange={(mode) => edits.setItemMode(item.id, mode)}
                onNoteChange={(note) => edits.setItemNote(item.id, note)}
              />
            ))}
          </Stack>

          <CompleteSelectionDialog
            digestId={digestId}
            officeId={officeId}
            selectedCount={edits.selectedCount}
            opened={completeOpen}
            onClose={() => setCompleteOpen(false)}
            flush={edits.flush}
            saveInFlight={edits.saving}
            onCompleted={() => {
              void digestQuery.refetch();
            }}
          />
        </>
      ) : null}
    </Stack>
  );
}