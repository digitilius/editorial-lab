// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Anchor, Stack } from "@mantine/core";
import type { Editor } from "@tiptap/core";
import { Link } from "react-router-dom";

import type { Finding } from "../findings/findingsApi";
import type { TrackedAnchor } from "../findings/liveAnchorTracking";
import { GlossaryDecisionCard } from "./GlossaryDecisionCard";

export function GlossaryFindingFooter({
  articleId,
  officeId,
  finding,
  editor,
  tracked,
  findings,
  canEdit,
}: {
  articleId: string;
  officeId: string;
  finding: Finding;
  editor: Editor | null;
  tracked: readonly TrackedAnchor[];
  findings: readonly Finding[];
  canEdit: boolean;
}) {
  const entryId = finding.glossaryEntryId;
  if (!entryId) return null;

  const glossaryUrl = `/offices/${officeId}/glossary?entryId=${entryId}&articleId=${articleId}`;

  return (
    <Stack gap="xs" data-testid="glossary-finding-footer">
      <GlossaryDecisionCard
        entryId={entryId}
        articleId={articleId}
        editor={editor}
        tracked={tracked}
        findings={findings}
        canEditArticle={canEdit}
        compact
      />
      <Anchor component={Link} to={glossaryUrl} size="sm">
        Открыть в глоссарии
      </Anchor>
    </Stack>
  );
}