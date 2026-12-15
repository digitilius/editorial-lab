// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Paper, Stack, Text } from "@mantine/core";
import type { JSONContent } from "@tiptap/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useEffect, useMemo } from "react";

import { DocumentMappingError, fromDocument, getTextEditorExtensions } from "./index";

function SupportedArticleEditor({ content, editable }: { content: JSONContent; editable: boolean }) {
  const editor = useEditor({
    extensions: getTextEditorExtensions(),
    content,
    editable,
    immediatelyRender: true,
  });

  useEffect(() => {
    editor?.setEditable(editable);
  }, [editor, editable]);

  return (
    <Stack gap="xs">
      <Paper withBorder p="md">
        <EditorContent editor={editor} />
      </Paper>
      {!editable && (
        <Text size="sm" c="dimmed">
          Только чтение: редактировать может текущий исполнитель
        </Text>
      )}
    </Stack>
  );
}

export function ArticleEditor({ doc, editable }: { doc: unknown; editable: boolean }) {
  const mapping = useMemo(() => {
    try {
      return { status: "supported" as const, content: fromDocument(doc) };
    } catch (error) {
      if (error instanceof DocumentMappingError) {
        return { status: "unsupported" as const, error };
      }
      throw error;
    }
  }, [doc]);

  if (mapping.status === "unsupported") {
    return (
      <Alert color="yellow" title="Текст нельзя открыть в редакторе">
        <Stack gap={4}>
          <Text size="sm">
            В документе есть версия схемы или элемент, которые эта версия приложения не поддерживает.
            Текст не изменён; обновите страницу или сообщите администратору.
          </Text>
          <Text size="xs" c="dimmed">
            {mapping.error.message}
          </Text>
        </Stack>
      </Alert>
    );
  }

  return <SupportedArticleEditor content={mapping.content} editable={editable} />;
}
