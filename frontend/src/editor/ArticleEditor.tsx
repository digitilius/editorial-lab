// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Paper, Stack, Text } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import type { Editor, JSONContent } from "@tiptap/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useCallback, useEffect, useMemo, useRef } from "react";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import {
  FindingDecorations,
  getFindingLivePresentation,
  getFindingTrackedAnchors,
  getSelectedFindingId,
  type FindingsPresentationSnapshot,
} from "../findings/findingDecorations";
import type { Finding } from "../findings/findingsSource";
import {
  DocumentMappingError,
  fromDocument,
  getTextEditorExtensions,
  toDocument,
  type DocumentJson,
} from "./index";
import { EditorToolbar } from "./EditorToolbar";
import { MediaImageWithView, MediaUrlContext } from "./mediaImageView";

const MEDIA_REFRESH_INTERVAL_MS = 30_000;
const EMPTY_FINDINGS: readonly Finding[] = [];

function SupportedArticleEditor({
  articleId,
  content,
  editable,
  findings,
  onChange,
  onMappingError,
  onPresentationChange,
  onEditorReady,
}: {
  articleId: string;
  content: JSONContent;
  editable: boolean;
  findings: readonly Finding[];
  onChange?: (doc: DocumentJson) => void;
  onMappingError?: (error: DocumentMappingError) => void;
  onPresentationChange?: (snapshot: FindingsPresentationSnapshot) => void;
  onEditorReady?: (editor: Editor | null) => void;
}) {
  const extensions = useMemo(
    () => [
      ...getTextEditorExtensions({ undoRedo: true }).filter(
        (extension) => extension.name !== "image",
      ),
      MediaImageWithView,
      FindingDecorations.configure({ findings: [] }),
    ],
    [],
  );
  const editor = useEditor({
    extensions,
    content,
    editable,
    immediatelyRender: true,
  });
  const mediaQuery = useQuery({
    queryKey: ["articleMedia", articleId],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}/media", {
          params: { path: { id: articleId } },
        }),
      ),
  });
  const mediaUrls = useMemo(
    () => new Map((mediaQuery.data ?? []).map((media) => [media.id, media.url] as const)),
    [mediaQuery.data],
  );
  const urlFor = useCallback((mediaId: string) => mediaUrls.get(mediaId), [mediaUrls]);
  const lastBrokenRefreshAt = useRef(Number.NEGATIVE_INFINITY);
  const refetchMedia = mediaQuery.refetch;
  const onBroken = useCallback(() => {
    const now = Date.now();
    if (now - lastBrokenRefreshAt.current < MEDIA_REFRESH_INTERVAL_MS) return;
    lastBrokenRefreshAt.current = now;
    void refetchMedia();
  }, [refetchMedia]);
  const mediaUrlContext = useMemo(() => ({ urlFor, onBroken }), [urlFor, onBroken]);

  useEffect(() => {
    editor?.setEditable(editable);
  }, [editor, editable]);

  useEffect(() => {
    editor?.commands.setFindings(findings);
  }, [editor, findings]);

  useEffect(() => {
    onEditorReady?.(editor ?? null);
    return () => onEditorReady?.(null);
  }, [editor, onEditorReady]);

  useEffect(() => {
    if (!editor) return;
    const notify = () =>
      onPresentationChange?.({
        livePresentation: getFindingLivePresentation(editor.state),
        tracked: getFindingTrackedAnchors(editor.state),
        selectedFindingId: getSelectedFindingId(editor.state),
      });
    notify();
    editor.on("transaction", notify);
    return () => {
      editor.off("transaction", notify);
    };
  }, [editor, onPresentationChange]);

  useEffect(() => {
    if (!editor || !editable) return;
    const handleUpdate = () => {
      try {
        onChange?.(toDocument(editor.getJSON()));
      } catch (error) {
        if (error instanceof DocumentMappingError) onMappingError?.(error);
        else throw error;
      }
    };
    editor.on("update", handleUpdate);
    return () => {
      editor.off("update", handleUpdate);
    };
  }, [editor, editable, onChange, onMappingError]);

  return (
    <Stack gap="xs">
      <EditorToolbar editor={editor} readOnly={!editable} />
      <Paper withBorder p="md">
        <MediaUrlContext.Provider value={mediaUrlContext}>
          <EditorContent editor={editor} />
        </MediaUrlContext.Provider>
      </Paper>
      {!editable && (
        <Text size="sm" c="dimmed">
          Только чтение: редактировать может текущий исполнитель
        </Text>
      )}
    </Stack>
  );
}

export function ArticleEditor({
  articleId,
  doc,
  editable,
  findings = EMPTY_FINDINGS,
  onChange,
  onMappingError,
  onPresentationChange,
  onEditorReady,
}: {
  articleId: string;
  doc: unknown;
  editable: boolean;
  findings?: readonly Finding[];
  onChange?: (doc: DocumentJson) => void;
  onMappingError?: (error: DocumentMappingError) => void;
  onPresentationChange?: (snapshot: FindingsPresentationSnapshot) => void;
  onEditorReady?: (editor: Editor | null) => void;
}) {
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
            В документе есть версия схемы или элемент, которые эта версия приложения не
            поддерживает. Текст не изменён; обновите страницу или сообщите администратору.
          </Text>
          <Text size="xs" c="dimmed">
            {mapping.error.message}
          </Text>
        </Stack>
      </Alert>
    );
  }

  return (
    <SupportedArticleEditor
      articleId={articleId}
      content={mapping.content}
      editable={editable}
      findings={findings}
      onChange={onChange}
      onMappingError={onMappingError}
      onPresentationChange={onPresentationChange}
      onEditorReady={onEditorReady}
    />
  );
}