// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Paper, Stack, Text, Title } from "@mantine/core";

import type { components } from "../api/schema";

export function WriterAssignmentPanel({
  article,
}: {
  article: components["schemas"]["Article"];
}) {
  const requirements = article.requirementsText?.trim();

  return (
    <Stack gap="md" data-testid="writer-assignment-panel">
      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Требования</Title>
          {requirements ? (
            <Text size="sm">{requirements}</Text>
          ) : (
            <Text size="sm" c="dimmed">
              Требования не указаны
            </Text>
          )}
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Источники</Title>
          <Text size="sm" c="dimmed" data-testid="writer-placeholder-sources">
            Источники появятся здесь
          </Text>
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>План</Title>
          <Text size="sm" c="dimmed" data-testid="writer-placeholder-outline">
            План появится здесь
          </Text>
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Чат с агентом</Title>
          <Text size="sm" c="dimmed" data-testid="writer-placeholder-chat">
            Чат с агентом появится здесь
          </Text>
        </Stack>
      </Paper>
    </Stack>
  );
}