// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Card, Stack, Tabs, Text, Title } from "@mantine/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useMemo } from "react";

import { translationModeLabel } from "../digests/digestLabels";
import { fromDocument, getTextEditorExtensions } from "../editor";
import type { ReleaseGate } from "./useReleaseGate";

export function ReleasePreviewPanel({ preview }: { preview: ReleaseGate["preview"] }) {
  const modeLabel =
    preview.translationMode != null ? translationModeLabel[preview.translationMode] : null;
  const originalTab = preview.originalLabel ?? "Оригинал";

  return (
    <Card withBorder padding="md">
      <Stack gap="sm">
        <Title order={4}>Предпросмотр</Title>
        <Tabs defaultValue="translation">
          <Tabs.List>
            <Tabs.Tab value="translation">Перевод</Tabs.Tab>
            <Tabs.Tab value="original">{originalTab}</Tabs.Tab>
            {modeLabel ? <Tabs.Tab value="mode">{modeLabel}</Tabs.Tab> : null}
          </Tabs.List>
          <Tabs.Panel value="translation" pt="sm">
            <PreviewBody preview={preview} />
          </Tabs.Panel>
          <Tabs.Panel value="original" pt="sm">
            <Text size="sm" c="dimmed">
              Вкладка оригинала — для ориентира по источнику («{originalTab}»). Текст оригинала
              открывается на экране вычитки.
            </Text>
          </Tabs.Panel>
          {modeLabel ? (
            <Tabs.Panel value="mode" pt="sm">
              <Text size="sm">Режим: {modeLabel}</Text>
            </Tabs.Panel>
          ) : null}
        </Tabs>
      </Stack>
    </Card>
  );
}

function PreviewBody({ preview }: { preview: ReleaseGate["preview"] }) {
  const content = useMemo(() => {
    if (!preview.body) return null;
    try {
      return fromDocument(preview.body);
    } catch {
      return null;
    }
  }, [preview.body]);

  const editor = useEditor({
    extensions: useMemo(() => getTextEditorExtensions({ undoRedo: false }), []),
    content: content ?? undefined,
    editable: false,
    immediatelyRender: true,
  });

  return (
    <Stack gap="sm">
      <Title order={3}>{preview.title}</Title>
      <Text size="sm">{preview.byline}</Text>
      {preview.editorNote ? (
        <Text size="sm" fs="italic">
          От редактора: {preview.editorNote}
        </Text>
      ) : null}
      {content && editor ? (
        <EditorContent editor={editor} />
      ) : (
        <Text size="sm" c="dimmed">
          Нет зафиксированной версии для предпросмотра
        </Text>
      )}
      {preview.aiDisclosureText ? (
        <Text size="xs" c="dimmed">
          {preview.aiDisclosureText}
        </Text>
      ) : null}
      {preview.tags.length > 0 ? (
        <Text size="xs">Метки: {preview.tags.join(", ")}</Text>
      ) : null}
    </Stack>
  );
}