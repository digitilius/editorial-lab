// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Button, Stack, Text, Title } from "@mantine/core";
import { Link } from "react-router-dom";

export function OnboardingPlaceholderPage() {
  return (
    <Stack gap="md" maw={480}>
      <Title order={2}>Добро пожаловать в Editorial Lab</Title>
      <Text c="dimmed">
        Мастер первичной настройки появится в следующем обновлении. Пока вы можете перейти к работе в
        приложении.
      </Text>
      <Button component={Link} to="/">
        Перейти к работе
      </Button>
    </Stack>
  );
}