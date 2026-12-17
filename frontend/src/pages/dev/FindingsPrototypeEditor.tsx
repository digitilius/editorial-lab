// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import { Paper } from "@mantine/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useEffect, useMemo } from "react";

import { fromDocument, getTextEditorExtensions } from "../../editor";
import { MediaImageWithView, MediaUrlContext } from "../../editor/mediaImageView";
import {
  FindingDecorations,
  getFindingLivePresentation,
  getFindingTrackedAnchors,
  getSelectedFindingId,
  type FindingLivePresentation,
} from "../../findings/findingDecorations";
import type { Finding } from "../../findings/findingsSource";
import type { TrackedAnchor } from "../../findings/liveAnchorTracking";
import { syntheticDocument } from "../../findings/mockFindings";

export type FindingsPresentationSnapshot = {
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
  tracked: TrackedAnchor[];
  selectedFindingId: string | null;
};

export function FindingsPrototypeEditor({
  findings,
  editable = true,
  onPresentationChange,
  onEditorReady,
}: {
  findings: readonly Finding[];
  editable?: boolean;
  onPresentationChange?: (snapshot: FindingsPresentationSnapshot) => void;
  onEditorReady?: (editor: Editor | null) => void;
}) {
  const content = useMemo(() => fromDocument(syntheticDocument), []);
  const extensions = useMemo(
    () => [
      ...getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }).filter((extension) => extension.name !== "image"),
      MediaImageWithView,
      FindingDecorations.configure({ findings }),
    ],
    [findings],
  );
  const editor = useEditor(
    {
      extensions,
      content,
      editable,
      immediatelyRender: true,
    },
    [findings],
  );

  useEffect(() => {
    editor?.setEditable(editable);
  }, [editor, editable]);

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

  return (
    <Paper withBorder p="md">
      <MediaUrlContext.Provider value={{ urlFor: () => undefined, onBroken: () => {} }}>
        <EditorContent editor={editor} />
      </MediaUrlContext.Provider>
    </Paper>
  );
}