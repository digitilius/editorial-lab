// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Badge,
  Button,
  Center,
  Checkbox,
  Group,
  Loader,
  Paper,
  SegmentedControl,
  Stack,
  Switch,
  Table,
  Text,
  Title,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import {
  getPassport,
  startRuns,
  type CheckRun,
  type CheckRunStatus,
  type CheckType,
  type RunScope,
} from "./findingsApi";
import { labelFindingType } from "./findingLabels";

const WAVE_1_CHECK_TYPES: CheckType[] = ["typography", "glossary", "style"];

const STATUS_LABELS: Record<CheckRunStatus, string> = {
  queued: "В очереди",
  running: "Выполняется",
  done: "Актуально",
  failed: "Ошибка",
  outdated: "Устарело",
};

const NOT_RUN_LABEL = "Не запускалась";

const SCOPE_LABELS: Record<RunScope, string> = {
  full: "Весь текст",
  changed_blocks: "Изменённые блоки",
};

function labelCheckType(type: CheckType): string {
  if (type === "typography" || type === "glossary" || type === "style") {
    return labelFindingType(type);
  }
  const extra: Partial<Record<CheckType, string>> = {
    requirements: "Требования",
    facts: "Факты",
    risks: "Риски",
    ai_signal: "AI-сигнал",
  };
  return extra[type] ?? type;
}

function formatDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("ru-RU", { dateStyle: "medium", timeStyle: "short" });
}

function indexLatestByType(runs: CheckRun[]): Map<CheckType, CheckRun> {
  const map = new Map<CheckType, CheckRun>();
  for (const run of runs) {
    if (!map.has(run.checkType)) {
      map.set(run.checkType, run);
    }
  }
  return map;
}

function formatFindingCounts(
  counts?: Record<string, number>,
  status?: CheckRunStatus,
): string | null {
  const mandatory = counts?.mandatory ?? 0;
  const advisory = counts?.advisory ?? 0;
  const hasKeys = counts != null && Object.keys(counts).length > 0;

  if (status === "done") {
    if (!hasKeys || (mandatory === 0 && advisory === 0)) {
      return "Без открытых находок";
    }
  } else if (!hasKeys || (mandatory === 0 && advisory === 0)) {
    return null;
  }

  const parts: string[] = [];
  if (mandatory > 0) parts.push(`Обязательных: ${mandatory}`);
  if (advisory > 0) parts.push(`Рекомендаций: ${advisory}`);

  if (parts.length === 0) {
    const entries = Object.entries(counts ?? {}).filter(([, n]) => n > 0);
    if (entries.length === 1) {
      return `Открытых: ${entries[0]![1]}`;
    }
    return null;
  }
  if (parts.length === 1) return parts[0]!;
  return parts.join(" · ");
}

export function passportHasActiveRuns(runs?: CheckRun[]): boolean {
  return runs?.some((run) => run.status === "queued" || run.status === "running") ?? false;
}

function statusBadgeColor(status: CheckRunStatus): string {
  switch (status) {
    case "queued":
      return "blue";
    case "running":
      return "yellow";
    case "done":
      return "green";
    case "failed":
      return "red";
    case "outdated":
      return "gray";
    default:
      return "gray";
  }
}

function StatusBadge({ status }: { status: CheckRunStatus }) {
  return (
    <Badge color={statusBadgeColor(status)} variant="light">
      {STATUS_LABELS[status]}
    </Badge>
  );
}

export function ChecksPassportPanel({ articleId }: { articleId: string }) {
  const queryClient = useQueryClient();
  const [selectedTypes, setSelectedTypes] = useState<CheckType[]>([...WAVE_1_CHECK_TYPES]);
  const [scope, setScope] = useState<RunScope>("full");
  const [selfCheck, setSelfCheck] = useState(false);
  const [runNotice, setRunNotice] = useState<{ color: "green"; text: string } | null>(null);
  const [runError, setRunError] = useState<string | null>(null);

  const passportQuery = useQuery({
    queryKey: queryKeys.passport(articleId),
    queryFn: () => getPassport(articleId),
    refetchInterval: (query) =>
      passportHasActiveRuns(query.state.data) ? 3000 : false,
  });

  const startMutation = useMutation({
    mutationFn: () =>
      startRuns(articleId, {
        types: selectedTypes,
        scope,
        ...(selfCheck ? { selfCheck: true } : {}),
      }),
    onMutate: () => {
      setRunNotice(null);
      setRunError(null);
    },
    onSuccess: async () => {
      setRunNotice({ color: "green", text: "Проверки поставлены в очередь" });
      setRunError(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
    },
    onError: (error: unknown) => {
      setRunNotice(null);
      setRunError(
        error instanceof ApiError ? error.message : "Не удалось запустить проверки",
      );
    },
  });

  if (passportQuery.isPending) {
    return (
      <Center mih={120}>
        <Loader aria-label="Загрузка журнала прогонов" />
      </Center>
    );
  }

  if (passportQuery.error) {
    const message =
      passportQuery.error instanceof ApiError
        ? passportQuery.error.message
        : "Не удалось загрузить журнал прогонов.";
    return (
      <Alert color="red" title="Не удалось загрузить журнал прогонов">
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{message}</Text>
          <Button size="xs" variant="light" onClick={() => void passportQuery.refetch()}>
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  const runs = passportQuery.data ?? [];
  const latestByType = indexLatestByType(runs);

  return (
    <Stack gap="md">
      <Stack gap="sm">
        {WAVE_1_CHECK_TYPES.map((type) => {
          const latest = latestByType.get(type);
          const status = latest?.status;
          const countsText =
            latest &&
            formatFindingCounts(latest.findingCounts, latest.status);
          return (
            <Paper key={type} withBorder p="sm">
              <Group justify="space-between" align="flex-start" wrap="wrap">
                <Text fw={500}>{labelCheckType(type)}</Text>
                <Group gap="sm" wrap="wrap">
                  {status ? (
                    <StatusBadge status={status} />
                  ) : (
                    <Badge color="gray" variant="light">
                      {NOT_RUN_LABEL}
                    </Badge>
                  )}
                  {latest?.version && (
                    <Text size="sm" c="dimmed">
                      v{latest.version.number}
                    </Text>
                  )}
                </Group>
              </Group>
              {countsText && (
                <Text size="sm" c="dimmed" mt={4}>
                  {countsText}
                </Text>
              )}
            </Paper>
          );
        })}
      </Stack>

      <Paper withBorder p="md">
        <Stack gap="md">
          <Title order={4}>Запуск проверок</Title>
          <Checkbox.Group
            label="Типы проверок"
            value={selectedTypes}
            onChange={(value) => setSelectedTypes(value as CheckType[])}
          >
            <Group mt="xs">
              {WAVE_1_CHECK_TYPES.map((type) => (
                <Checkbox key={type} value={type} label={labelCheckType(type)} />
              ))}
            </Group>
          </Checkbox.Group>
          <SegmentedControl
            aria-label="Охват проверки"
            value={scope}
            onChange={(value) => setScope(value as RunScope)}
            data={[
              { label: SCOPE_LABELS.full, value: "full" },
              { label: SCOPE_LABELS.changed_blocks, value: "changed_blocks" },
            ]}
          />
          <Switch
            label="Самопроверка"
            checked={selfCheck}
            onChange={(event) => setSelfCheck(event.currentTarget.checked)}
          />
          <Button
            onClick={() => startMutation.mutate()}
            loading={startMutation.isPending}
            disabled={selectedTypes.length === 0 || startMutation.isPending}
          >
            Запустить проверки
          </Button>
          {runNotice && (
            <Alert color={runNotice.color} py="xs" px="sm">
              <Text size="sm">{runNotice.text}</Text>
            </Alert>
          )}
          {runError && (
            <Alert color="red" py="xs" px="sm">
              <Text size="sm">{runError}</Text>
            </Alert>
          )}
        </Stack>
      </Paper>

      <div>
        <Title order={4} mb="sm">
          Журнал прогонов
        </Title>
        {runs.length === 0 ? (
          <Text c="dimmed">Прогонов пока нет</Text>
        ) : (
          <Table.ScrollContainer minWidth={700}>
            <Table striped highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>Версия</Table.Th>
                  <Table.Th>Тип</Table.Th>
                  <Table.Th>Охват</Table.Th>
                  <Table.Th>Статус</Table.Th>
                  <Table.Th>Инициатор</Table.Th>
                  <Table.Th>Начало</Table.Th>
                  <Table.Th>Окончание</Table.Th>
                  <Table.Th>Находки</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {runs.map((run) => {
                  const countsText = formatFindingCounts(run.findingCounts, run.status);
                  return (
                    <Table.Tr key={run.id}>
                      <Table.Td>v{run.version.number}</Table.Td>
                      <Table.Td>{labelCheckType(run.checkType)}</Table.Td>
                      <Table.Td>
                        {run.scope ? SCOPE_LABELS[run.scope] : "—"}
                      </Table.Td>
                      <Table.Td>
                        <StatusBadge status={run.status} />
                      </Table.Td>
                      <Table.Td>{run.initiator?.fullName ?? "—"}</Table.Td>
                      <Table.Td>
                        {run.startedAt ? formatDate(run.startedAt) : "—"}
                      </Table.Td>
                      <Table.Td>
                        {run.finishedAt ? formatDate(run.finishedAt) : "—"}
                      </Table.Td>
                      <Table.Td>
                        {countsText ?? "—"}
                        {run.status === "failed" && run.error && (
                          <Text c="red" size="sm">
                            {run.error}
                          </Text>
                        )}
                      </Table.Td>
                    </Table.Tr>
                  );
                })}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        )}
      </div>
    </Stack>
  );
}