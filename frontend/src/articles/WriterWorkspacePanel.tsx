// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Accordion, Paper, Stack, Text, Title } from "@mantine/core";
import type { Editor } from "@tiptap/core";

import type { components } from "../api/schema";
import { ChatPanel, type ChatOutboundRequest } from "./ChatPanel";
import { OutlinePanel } from "./OutlinePanel";
import { SourcesPanel } from "./SourcesPanel";
import type { WriterAttachedSelection } from "./writerSelection";

export type WriterWorkspacePanelProps = {
  articleId: string;
  article: components["schemas"]["Article"];
  editor: Editor | null;
  attachedSelection: WriterAttachedSelection | null;
  onClearAttachedSelection: () => void;
  outboundRequest: ChatOutboundRequest | null;
  onOutboundRequestConsumed: () => void;
  onGeneratingChange: (generating: boolean) => void;
};

export function WriterWorkspacePanel({
  articleId,
  article,
  editor,
  attachedSelection,
  onClearAttachedSelection,
  outboundRequest,
  onOutboundRequestConsumed,
  onGeneratingChange,
}: WriterWorkspacePanelProps) {
  const requirements = article.requirementsText?.trim();

  return (
    <Stack gap="md" data-testid="writer-workspace-panel">
      {requirements ? (
        <Text size="sm" c="dimmed">
          Требования: {requirements}
        </Text>
      ) : null}
      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={5}>Чат с агентом</Title>
          <ChatPanel
            articleId={articleId}
            editor={editor}
            canCompose={article.canEdit}
            canDecideProposals={article.canEdit}
            attachedSelection={attachedSelection}
            onClearAttachedSelection={onClearAttachedSelection}
            outboundRequest={outboundRequest}
            onOutboundRequestConsumed={onOutboundRequestConsumed}
            onGeneratingChange={onGeneratingChange}
          />
        </Stack>
      </Paper>
      <Accordion variant="contained" defaultValue={null}>
        <Accordion.Item value="sources">
          <Accordion.Control>Источники</Accordion.Control>
          <Accordion.Panel>
            <SourcesPanel articleId={articleId} />
          </Accordion.Panel>
        </Accordion.Item>
        <Accordion.Item value="outline">
          <Accordion.Control>План</Accordion.Control>
          <Accordion.Panel>
            <OutlinePanel articleId={articleId} />
          </Accordion.Panel>
        </Accordion.Item>
      </Accordion>
    </Stack>
  );
}