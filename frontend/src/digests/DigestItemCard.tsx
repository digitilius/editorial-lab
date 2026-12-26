// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Anchor,
  Badge,
  Card,
  Checkbox,
  Group,
  SegmentedControl,
  Stack,
  Text,
  Textarea,
  Title,
} from "@mantine/core";
import { Link } from "react-router-dom";

import type { components } from "../api/schema";
import { translationModeLabel } from "./digestLabels";
import type { ItemEditState } from "./useDigestItemEdits";
import { isSafeHttpUrl, sourceHostname } from "./sourceUrl";

type DigestItem = components["schemas"]["DigestItem"];
type DigestStatus = components["schemas"]["DigestStatus"];
type TranslationMode = components["schemas"]["TranslationMode"];

export function DigestItemCard({
  item,
  edit,
  status,
  editable,
  onSelectedChange,
  onModeChange,
  onNoteChange,
}: {
  item: DigestItem;
  edit: ItemEditState | undefined;
  status: DigestStatus | undefined;
  editable: boolean;
  onSelectedChange?: (selected: boolean) => void;
  onModeChange?: (mode: TranslationMode) => void;
  onNoteChange?: (note: string) => void;
}) {
  const state = edit ?? {
    selected: item.selected === true,
    translationMode: item.translationMode,
    assistantNote: item.assistantNote ?? "",
  };
  const selected = state.selected;
  const showCompleted = status === "COMPLETED" && selected;
  const readOnly = !editable;
  const controlsDisabled = readOnly || !selected;

  const sourceLabel = item.sourceUrl ? sourceHostname(item.sourceUrl) : "—";
  const safeUrl = isSafeHttpUrl(item.sourceUrl) ? item.sourceUrl : null;

  return (
    <Card withBorder padding="md" radius="md">
      <Stack gap="sm">
        <Group justify="space-between" align="flex-start" wrap="nowrap">
          <Stack gap={4} style={{ flex: 1 }}>
            <Group gap="xs">
              <Text size="sm" c="dimmed">
                {sourceLabel}
              </Text>
              {safeUrl ? (
                <Anchor href={safeUrl} target="_blank" rel="noopener noreferrer" size="sm">
                  Открыть источник
                </Anchor>
              ) : null}
            </Group>
            <Title order={4}>{item.title}</Title>
          </Stack>
          {showCompleted ? (
            <Badge color="green" variant="light">
              Выбрано
            </Badge>
          ) : null}
        </Group>

        <Text size="sm" c={item.summary ? undefined : "dimmed"}>
          {item.summary?.trim() ? item.summary : "Краткое описание отсутствует"}
        </Text>

        {item.recommendation ? (
          <Stack gap={4}>
            <Text size="sm" fw={600}>
              Рекомендация ассистента
            </Text>
            <Text size="sm">{item.recommendation}</Text>
          </Stack>
        ) : null}

        {readOnly && status === "COMPLETED" && selected ? (
          <Stack gap="xs">
            {state.translationMode ? (
              <Text size="sm">
                Режим: {translationModeLabel[state.translationMode]}
              </Text>
            ) : null}
            {state.assistantNote.trim() ? (
              <Text size="sm">Комментарий: {state.assistantNote}</Text>
            ) : null}
            {item.createdArticleId ? (
              <Anchor component={Link} to={`/articles/${item.createdArticleId}`} size="sm">
                Открыть материал перевода
              </Anchor>
            ) : null}
          </Stack>
        ) : (
          <>
            <Checkbox
              label="В перевод"
              checked={selected}
              disabled={readOnly}
              onChange={(event) => onSelectedChange?.(event.currentTarget.checked)}
            />
            <Stack gap="xs">
              <Text size="sm" fw={500}>
                Режим перевода
              </Text>
              <SegmentedControl
                value={state.translationMode ?? "full"}
                disabled={controlsDisabled}
                onChange={(value) => onModeChange?.(value as TranslationMode)}
                data={[
                  { label: translationModeLabel.full, value: "full" },
                  { label: translationModeLabel.summary, value: "summary" },
                ]}
              />
            </Stack>
            <Textarea
              label="Комментарий ассистенту"
              value={state.assistantNote}
              disabled={controlsDisabled}
              autosize
              minRows={2}
              onChange={(event) => onNoteChange?.(event.currentTarget.value)}
            />
            {status === "COMPLETED" && item.createdArticleId ? (
              <Anchor component={Link} to={`/articles/${item.createdArticleId}`} size="sm">
                Открыть материал перевода
              </Anchor>
            ) : null}
          </>
        )}
      </Stack>
    </Card>
  );
}