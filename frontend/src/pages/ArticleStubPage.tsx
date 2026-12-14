// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Anchor, Stack, Text, Title } from "@mantine/core";
import { Link, useLocation } from "react-router-dom";

interface ArticleLocationState {
  importWarnings?: string[];
}

export function ArticleStubPage() {
  const location = useLocation();
  const state = location.state as ArticleLocationState | null;
  const warnings = state?.importWarnings?.filter((warning) => warning.trim().length > 0) ?? [];

  return (
    <Stack gap="md">
      <Title order={2}>Материал</Title>
      {warnings.length > 0 && (
        <Alert color="yellow" title="Предупреждения импорта">
          <Stack gap={4}>
            {warnings.map((warning, index) => (
              <Text key={`${index}-${warning}`} size="sm">
                {warning}
              </Text>
            ))}
          </Stack>
        </Alert>
      )}
      <Text c="dimmed">Карточка материала появится в следующих задачах</Text>
      <Anchor component={Link} to="/">
        К моим действиям
      </Anchor>
    </Stack>
  );
}
