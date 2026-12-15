// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Box, Text } from "@mantine/core";
import { NodeViewWrapper, ReactNodeViewRenderer, type NodeViewProps } from "@tiptap/react";
import { createContext, useContext, useRef } from "react";

import { MediaImage } from "./extensions";

interface MediaUrlContextValue {
  urlFor(mediaId: string): string | undefined;
  onBroken(): void;
}

export const MediaUrlContext = createContext<MediaUrlContextValue>({
  urlFor: () => undefined,
  onBroken: () => undefined,
});

function MediaImageView({ node }: NodeViewProps) {
  const { urlFor, onBroken } = useContext(MediaUrlContext);
  // Remember which signed URL was reported, so a refreshed URL can be reported again.
  const reportedUrl = useRef<string | null>(null);
  const mediaId = node.attrs.mediaId as string;
  const alt = (node.attrs.alt as string | null | undefined) ?? "";
  const url = urlFor(mediaId);

  const handleBroken = () => {
    if (!url || reportedUrl.current === url) return;
    reportedUrl.current = url;
    onBroken();
  };

  return (
    <NodeViewWrapper>
      {url ? (
        <img src={url} alt={alt} style={{ maxWidth: "100%" }} onError={handleBroken} />
      ) : (
        <Box p="sm" style={{ border: "1px dashed var(--mantine-color-gray-5)" }}>
          <Text size="sm">Картинка недоступна</Text>
          {alt.length > 0 && <Text size="sm">{alt}</Text>}
        </Box>
      )}
    </NodeViewWrapper>
  );
}

export const MediaImageWithView = MediaImage.extend({
  addNodeView() {
    return ReactNodeViewRenderer(MediaImageView);
  },
});
