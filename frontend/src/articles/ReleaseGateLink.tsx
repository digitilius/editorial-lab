// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Anchor } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { unwrap } from "../api/problem";

export function ReleaseGateLink({ articleId }: { articleId: string }) {
  const panelQuery = useQuery({
    queryKey: queryKeys.articlePanel(articleId),
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/panel", {
          params: { path: { id: articleId } },
        }),
      ),
  });
  const panel = panelQuery.data;
  if (panel?.currentAction !== "release") {
    return null;
  }
  return (
    <Anchor component={Link} to={`/articles/${articleId}/release-gate`} size="sm">
      Шлюз выпуска
    </Anchor>
  );
}