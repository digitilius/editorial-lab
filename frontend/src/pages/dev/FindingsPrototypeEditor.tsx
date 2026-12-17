// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Paper } from "@mantine/core";
import { EditorContent, useEditor } from "@tiptap/react";
import { useMemo } from "react";

import { fromDocument, getTextEditorExtensions } from "../../editor";
import { MediaImageWithView, MediaUrlContext } from "../../editor/mediaImageView";
import { FindingDecorations } from "../../findings/findingDecorations";
import type { Finding } from "../../findings/findingsSource";
import { syntheticDocument } from "../../findings/mockFindings";

export function FindingsPrototypeEditor({ findings }: { findings: readonly Finding[] }) {
  const content = useMemo(() => fromDocument(syntheticDocument), []);
  const extensions = useMemo(
    () => [
      ...getTextEditorExtensions({ uniqueBlockId: false }).filter((extension) => extension.name !== "image"),
      MediaImageWithView,
      FindingDecorations.configure({ findings }),
    ],
    [findings],
  );
  const editor = useEditor(
    {
      extensions,
      content,
      editable: false,
      immediatelyRender: true,
    },
    [findings],
  );

  return (
    <Paper withBorder p="md">
      <MediaUrlContext.Provider value={{ urlFor: () => undefined, onBroken: () => {} }}>
        <EditorContent editor={editor} />
      </MediaUrlContext.Provider>
    </Paper>
  );
}