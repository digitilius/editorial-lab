// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Button, Center, Stack, Text, Title } from "@mantine/core";

import { useAuth } from "./AuthProvider";

export function SignedOutPage() {
  const { login } = useAuth();

  return (
    <Center mih={240}>
      <Stack gap="md" align="flex-start">
        <Title order={2}>Вы вышли из системы</Title>
        <Text c="dimmed">Чтобы продолжить работу, войдите снова.</Text>
        <Button onClick={() => void login("/")}>Войти снова</Button>
      </Stack>
    </Center>
  );
}
