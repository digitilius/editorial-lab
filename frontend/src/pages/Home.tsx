// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Button, Stack, Text, Title } from "@mantine/core";
import { Link } from "react-router-dom";

// Placeholder for issue 1.8.3 (My actions); no data is loaded here yet.
export function Home() {
  return (
    <Stack gap="sm" align="flex-start">
      <Title order={2}>Мои действия</Title>
      <Text c="dimmed">Мои действия появятся здесь</Text>
      <Button component={Link} to="/articles/new">
        Новый материал
      </Button>
    </Stack>
  );
}
