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
  TextInput,
  Title,
} from "@mantine/core";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";

import { apiClient } from "../api/client";
import { actionTypeLabel, type ArticleState } from "../api/labels";
import { ApiError, unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import { useMe } from "../auth";
import { officeOptions, stateOptions } from "./filterOptions";
import { useActionFilters } from "./useListFilters";

type WorkAction = components["schemas"]["WorkAction"];
type WorkSubjectType = components["schemas"]["WorkSubjectType"];

const dateFormatter = new Intl.DateTimeFormat("ru-RU");

const SUBJECT_TYPE_OPTIONS: { value: WorkSubjectType | ""; label: string }[] = [
  { value: "", label: "Все типы" },
  { value: "ARTICLE", label: "Материал" },
  { value: "DIGEST", label: "Дайджест" },
  { value: "GLOSSARY_ENTRY", label: "Термин глоссария" },
];

function formatDate(value: string): string {
  const [y, m, d] = value.split("-").map(Number);
  if (!y || !m || !d) return value;
  return dateFormatter.format(new Date(y, m - 1, d));
}

function todayLocal(): Date {
  const now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), now.getDate());
}

function isOverdue(deadline: string | undefined | null, today: Date): boolean {
  if (!deadline) return false;
  const [y, m, d] = deadline.split("-").map(Number);
  if (!y || !m || !d) return false;
  return new Date(y, m - 1, d).getTime() < today.getTime();
}

function sortActions(actions: WorkAction[], today: Date): WorkAction[] {
  return [...actions].sort((a, b) => {
    const aOver = isOverdue(a.deadline, today);
    const bOver = isOverdue(b.deadline, today);
    if (aOver !== bOver) return aOver ? -1 : 1;
    const aDeadline = a.deadline ?? "9999-12-31";
    const bDeadline = b.deadline ?? "9999-12-31";
    if (aDeadline !== bDeadline) return aDeadline.localeCompare(bDeadline);
    return a.createdAt.localeCompare(b.createdAt);
  });
}

function articleActionHref(action: WorkAction): string {
  if (action.subjectType === "ARTICLE" && action.actionType === "release") {
    return `/articles/${action.subjectId}/release-gate`;
  }
  if (action.subjectType === "ARTICLE") {
    return `/articles/${action.subjectId}`;
  }
  return "#";
}

function SubjectCell({ action }: { action: WorkAction }) {
  if (action.subjectType === "ARTICLE") {
    return (
      <Anchor component={Link} to={articleActionHref(action)} fw={500}>
        {action.subjectTitle}
      </Anchor>
    );
  }
  if (action.subjectType === "GLOSSARY_ENTRY") {
    return (
      <Group gap="xs" wrap="nowrap">
        <Badge size="sm" variant="light">
          Термин
        </Badge>
        <Anchor component={Link} to={`/glossary-entries/${action.subjectId}/review`} fw={500}>
          {action.subjectTitle}
        </Anchor>
      </Group>
    );
  }
  if (action.subjectType === "DIGEST") {
    const title =
      action.office?.id != null ? (
        <Anchor
          component={Link}
          to={`/offices/${action.office.id}/digests/${action.subjectId}`}
          fw={500}
        >
          {action.subjectTitle}
        </Anchor>
      ) : (
        <Text fw={500}>{action.subjectTitle}</Text>
      );
    return (
      <Group gap="xs" wrap="nowrap">
        <Badge size="sm" variant="light">
          Дайджест
        </Badge>
        {title}
      </Group>
    );
  }
  return <Text fw={500}>{action.subjectTitle}</Text>;
}

export function MyActionsPage() {
  const { filters, setFilter } = useActionFilters();
  const { data: me } = useMe();
  const today = todayLocal();

  const query = useQuery({
    queryKey: queryKeys.actions(filters),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/actions", {
          params: {
            query: {
              office: filters.office || undefined,
              state: filters.state || undefined,
              deadlineBefore: filters.deadlineBefore || undefined,
              subjectType: filters.subjectType || undefined,
            },
          },
        }),
      ),
    placeholderData: keepPreviousData,
  });

  const actions = query.data ? sortActions(query.data, today) : [];

  return (
    <Stack gap="md">
      <Group justify="space-between" align="center">
        <Title order={2}>Мои действия</Title>
        <Button component={Link} to="/articles/new">
          Новый материал
        </Button>
      </Group>

      <Group align="flex-end" gap="sm">
        <Select
          label="Редакция"
          data={officeOptions(me?.memberships)}
          value={filters.office}
          onChange={(value) => setFilter({ office: value ?? "" })}
          w={260}
        />
        <Select
          label="Тип субъекта"
          data={SUBJECT_TYPE_OPTIONS}
          value={filters.subjectType}
          onChange={(value) =>
            setFilter({ subjectType: (value as WorkSubjectType | "") || "" })
          }
          w={220}
        />
        <Select
          label="Состояние"
          data={stateOptions}
          value={filters.state}
          onChange={(value) =>
            setFilter({ state: (value as ArticleState | "") || "" })
          }
          w={240}
        />
        <TextInput
          label="Срок до"
          type="date"
          value={filters.deadlineBefore}
          onChange={(event) => setFilter({ deadlineBefore: event.currentTarget.value })}
          w={180}
        />
      </Group>

      {query.isPending && <Loader aria-label="Загрузка" />}

      {query.isError && (
        <Alert color="red" title="Не удалось загрузить действия">
          <Stack gap="xs" align="flex-start">
            <Text size="sm">
              {query.error instanceof ApiError ? query.error.message : "Неизвестная ошибка"}
            </Text>
            <Button size="xs" variant="light" onClick={() => void query.refetch()}>
              Повторить
            </Button>
          </Stack>
        </Alert>
      )}

      {query.isSuccess && actions.length === 0 && <Text c="dimmed">Действий нет</Text>}

      {query.isSuccess && actions.length > 0 && (
        <Table striped highlightOnHover>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>Субъект</Table.Th>
              <Table.Th>Редакция</Table.Th>
              <Table.Th>Действие</Table.Th>
              <Table.Th>Срок</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {actions.map((action) => {
              const overdue = isOverdue(action.deadline, today);
              return (
                <Table.Tr key={action.id}>
                  <Table.Td>
                    <SubjectCell action={action} />
                  </Table.Td>
                  <Table.Td>{action.office?.name ?? "—"}</Table.Td>
                  <Table.Td>{actionTypeLabel[action.actionType]}</Table.Td>
                  <Table.Td>
                    {action.deadline ? (
                      <Group gap={6} wrap="nowrap">
                        <Text size="sm" c={overdue ? "red" : undefined}>
                          {formatDate(action.deadline)}
                        </Text>
                        {overdue && (
                          <Text size="sm" c="red">
                            просрочено
                          </Text>
                        )}
                      </Group>
                    ) : (
                      <Text size="sm" c="dimmed">
                        —
                      </Text>
                    )}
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
