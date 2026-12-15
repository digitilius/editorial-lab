// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Anchor,
  Badge,
  Button,
  Group,
  Loader,
  Pagination,
  Select,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
} from "@mantine/core";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useEffect, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";

import { apiClient } from "../api/client";
import { articleStateColor, articleStateLabel } from "../api/labels";
import { ApiError, unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";
import type { ArticleState } from "../api/labels";
import { useMe } from "../auth";
import { officeOptions, stateOptions } from "./filterOptions";
import { useArticleFilters } from "./useListFilters";

const PAGE_SIZE = 20;


export function ArticlesPage() {
  const { filters, setFilter } = useArticleFilters();
  const { data: me } = useMe();
  const [searchDraft, setSearchDraft] = useState(filters.q);

  // Keep the draft in sync when the URL changes externally (back/forward, link).
  const [prevQ, setPrevQ] = useState(filters.q);
  if (filters.q !== prevQ) {
    setPrevQ(filters.q);
    setSearchDraft(filters.q);
  }

  const query = useQuery({
    queryKey: queryKeys.articles(filters),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles", {
          params: {
            query: {
              office: filters.office || undefined,
              state: filters.state || undefined,
              q: filters.q || undefined,
              page: filters.page,
              size: PAGE_SIZE,
            },
          },
        }),
      ),
    placeholderData: keepPreviousData,
  });

  const total = query.data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  // If the current page is past the last page (stale URL or list shrank after refetch),
  // jump to the last available page so the user is not stuck on an empty view.
  useEffect(() => {
    if (
      !query.isPlaceholderData &&
      query.isSuccess &&
      query.data.items.length === 0 &&
      query.data.total > 0 &&
      filters.page > 0
    ) {
      setFilter({ page: Math.max(0, totalPages - 1) }, { keepPage: true });
    }
  }, [query.isSuccess, query.isPlaceholderData, query.data, filters.page, totalPages, setFilter]);

  function submitSearch(event: FormEvent) {
    event.preventDefault();
    setFilter({ q: searchDraft });
  }

  return (
    <Stack gap="md">
      <Title order={2}>Материалы</Title>

      <Group align="flex-end" gap="sm">
        <Select
          label="Редакция"
          data={officeOptions(me?.memberships)}
          value={filters.office}
          onChange={(value) => setFilter({ office: value ?? "" })}
          w={260}
        />
        <Select
          label="Состояние"
          data={stateOptions}
          value={filters.state}
          onChange={(value) => setFilter({ state: (value as ArticleState | "") || "" })}
          w={240}
        />
        <form onSubmit={submitSearch}>
          <Group align="flex-end" gap="xs">
            <TextInput
              label="Поиск"
              value={searchDraft}
              onChange={(event) => setSearchDraft(event.currentTarget.value)}
              w={260}
            />
            <Button type="submit" variant="light">
              Найти
            </Button>
          </Group>
        </form>
      </Group>

      {query.isPending && <Loader aria-label="Загрузка" />}

      {query.isError && (
        <Alert color="red" title="Не удалось загрузить материалы">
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

      {query.isSuccess && query.data.total === 0 && <Text c="dimmed">Материалов нет</Text>}

      {query.isSuccess && query.data.items.length > 0 && (
        <>
          <Table striped highlightOnHover>
            <Table.Thead>
              <Table.Tr>
                <Table.Th>Материал</Table.Th>
                <Table.Th>Редакция</Table.Th>
                <Table.Th>Состояние</Table.Th>
              </Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {query.data.items.map((article) => (
                <Table.Tr key={article.id}>
                  <Table.Td>
                    <Anchor component={Link} to={`/articles/${article.id}`} fw={500}>
                      {article.title}
                    </Anchor>
                  </Table.Td>
                  <Table.Td>{article.office?.name ?? "—"}</Table.Td>
                  <Table.Td>
                    <Badge color={articleStateColor[article.state]} variant="light">
                      {articleStateLabel[article.state]}
                    </Badge>
                  </Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
          {totalPages > 1 && (
            <Pagination
              total={totalPages}
              value={filters.page + 1}
              onChange={(page) => setFilter({ page: page - 1 }, { keepPage: true })}
            />
          )}
        </>
      )}
    </Stack>
  );
}
