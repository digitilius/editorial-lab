// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Paper } from "@mantine/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useEffect, useMemo } from "react";

import { fromDocument, getTextEditorExtensions } from "../../editor";
import { MediaImageWithView, MediaUrlContext } from "../../editor/mediaImageView";
import {
  FindingDecorations,
  getFindingLivePresentation,
  type FindingLivePresentation,
} from "../../findings/findingDecorations";
import type { Finding } from "../../findings/findingsSource";
import { syntheticDocument } from "../../findings/mockFindings";

export function FindingsPrototypeEditor({
  findings,
  onLivePresentationChange,
}: {
  findings: readonly Finding[];
  onLivePresentationChange?: (map: ReadonlyMap<string, FindingLivePresentation>) => void;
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
      editable: true,
      immediatelyRender: true,
    },
    [findings],
  );

  useEffect(() => {
    if (!editor) return;
    const notify = () => onLivePresentationChange?.(getFindingLivePresentation(editor.state));
    notify();
    editor.on("transaction", notify);
    return () => {
      editor.off("transaction", notify);
    };
  }, [editor, onLivePresentationChange]);

  return (
    <Paper withBorder p="md">
      <MediaUrlContext.Provider value={{ urlFor: () => undefined, onBroken: () => {} }}>
        <EditorContent editor={editor} />
      </MediaUrlContext.Provider>
    </Paper>
  );
}