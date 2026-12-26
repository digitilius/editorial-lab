// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Badge, Card, Group, Stack, Text, Title } from "@mantine/core";

import type { components } from "../api/schema";

type Checklist = components["schemas"]["ReleaseGateChecklist"];

export function PublicationStandardsCard({ checklist }: { checklist: Checklist }) {
  return (
    <Card withBorder padding="md">
      <Stack gap="sm">
        <Group justify="space-between">
          <Title order={4}>Стандарты публикации</Title>
          <Group gap="xs">
            <Badge color="green" variant="light">
              Пройдено: {checklist.passedCount}
            </Badge>
            <Badge color="red" variant="light">
              Блокирует: {checklist.blockingCount}
            </Badge>
          </Group>
        </Group>
        <Stack gap="xs">
          {checklist.items.map((item) => (
            <Group key={item.id} justify="space-between" align="flex-start" wrap="nowrap">
              <Stack gap={2} style={{ flex: 1 }}>
                <Text size="sm" fw={500}>
                  {item.title}
                </Text>
                <Text size="xs" c="dimmed">
                  {item.summary}
                </Text>
                {item.detail ? (
                  <Text size="xs" style={{ whiteSpace: "pre-wrap" }}>
                    {item.detail}
                  </Text>
                ) : null}
              </Stack>
              <Badge
                size="sm"
                color={item.status === "passed" ? "green" : "red"}
                variant="light"
              >
                {item.status === "passed" ? "ok" : "!"}
              </Badge>
            </Group>
          ))}
        </Stack>
      </Stack>
    </Card>
  );
}