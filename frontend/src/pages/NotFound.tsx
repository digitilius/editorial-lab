// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Stack, Text, Title } from "@mantine/core";

export function NotFound() {
  return (
    <Stack gap="sm">
      <Title order={2}>Страница не найдена</Title>
      <Text c="dimmed">Похоже, такой страницы нет. Проверьте адрес.</Text>
    </Stack>
  );
}
