// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Anchor, Stack, Text, Title } from "@mantine/core";
import { Link } from "react-router-dom";

export function ArticleStubPage() {
  return (
    <Stack gap="sm">
      <Title order={2}>Материал</Title>
      <Text c="dimmed">Карточка материала появится в следующих задачах</Text>
      <Anchor component={Link} to="/">
        К моим действиям
      </Anchor>
    </Stack>
  );
}
