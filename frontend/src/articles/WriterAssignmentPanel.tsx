// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Group, Loader, Paper, Stack, Text, Title } from "@mantine/core";

import type { components } from "../api/schema";
import { ChatPanel } from "./ChatPanel";
import { OutlinePanel } from "./OutlinePanel";
import { SourcesPanel } from "./SourcesPanel";
import {
  type WriterDraftJobTiming,
  useWriterDraftJob,
} from "./useWriterDraftJob";

export function WriterAssignmentPanel({
  article,
  writerDraftTiming,
}: {
  article: components["schemas"]["Article"];
  writerDraftTiming?: WriterDraftJobTiming;
}) {
  const requirements = article.requirementsText?.trim();
  const draftJob = useWriterDraftJob(article.id, writerDraftTiming);

  return (
    <Stack gap="md" data-testid="writer-assignment-panel">
      <Paper withBorder p="md" radius="md">
        <Stack gap="sm">
          <Title order={4}>Черновик агента</Title>
          <Text size="sm" c="dimmed">
            Агент напишет черновик по плану и источникам. Результат станет версией 1.
          </Text>
          <Group gap="sm" align="center">
            <Button
              data-testid="writer-draft-button"
              disabled={draftJob.busy}
              loading={draftJob.phase === "posting"}
              onClick={() => void draftJob.start()}
            >
              Написать черновик
            </Button>
            {draftJob.waiting ? (
              <Group gap="xs" data-testid="writer-draft-progress">
                <Loader size="sm" aria-label="Агент пишет черновик" />
                <Text size="sm">Агент пишет черновик…</Text>
              </Group>
            ) : null}
          </Group>
          {draftJob.resumeNotice ? (
            <Alert color="blue" variant="light">
              {draftJob.resumeNotice}
            </Alert>
          ) : null}
          {draftJob.errorMessage ? (
            <Alert color="red">{draftJob.errorMessage}</Alert>
          ) : null}
          {draftJob.timedOut ? (
            <Alert color="yellow">
              Черновик пока не готов. Если агент не справился, попробуйте ещё раз
            </Alert>
          ) : null}
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Требования</Title>
          {requirements ? (
            <Text size="sm">{requirements}</Text>
          ) : (
            <Text size="sm" c="dimmed">
              Требования не указаны
            </Text>
          )}
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Источники</Title>
          <SourcesPanel articleId={article.id} />
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>План</Title>
          <OutlinePanel articleId={article.id} />
        </Stack>
      </Paper>

      <Paper withBorder p="md" radius="md">
        <Stack gap="xs">
          <Title order={4}>Чат с агентом</Title>
          <ChatPanel articleId={article.id} />
        </Stack>
      </Paper>
    </Stack>
  );
}