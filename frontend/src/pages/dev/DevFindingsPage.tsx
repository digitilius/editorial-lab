// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Box, Group, Stack, Switch } from "@mantine/core";
import { useMediaQuery } from "@mantine/hooks";
import type { Editor } from "@tiptap/core";
import { useCallback, useLayoutEffect, useMemo, useState } from "react";

import { activateFindingInEditor, isFindingNavigable } from "../../findings/findingSelection";

import type { FindingLivePresentation } from "../../findings/findingDecorations";
import { FindingMarginList, groupMarginFindings } from "../../findings/FindingMarginList";
import {
  FINDINGS_MARGIN_NARROW_MEDIA,
  partitionAnchoredMarginFindings,
  useCardHeightMap,
  useFindingMarginLayout,
} from "../../findings/marginCardLayout";
import { mockFindings } from "../../findings/mockFindings";
import { filterPrototypeFindings } from "../../findings/prototypeFindingsFilter";
import type { TrackedAnchor } from "../../findings/liveAnchorTracking";
import { FindingsPrototypeEditor } from "./FindingsPrototypeEditor";

export function DevFindingsPage() {
  const [showAllStatuses, setShowAllStatuses] = useState(false);
  const [editorEditable, setEditorEditable] = useState(true);
  const [livePresentation, setLivePresentation] = useState<ReadonlyMap<string, FindingLivePresentation>>(
    () => new Map(),
  );
  const [tracked, setTracked] = useState<readonly TrackedAnchor[]>([]);
  const [selectedFindingId, setSelectedFindingId] = useState<string | null>(null);
  const [editor, setEditor] = useState<Editor | null>(null);
  const [layoutRoot, setLayoutRoot] = useState<HTMLDivElement | null>(null);
  const [laneRoot, setLaneRoot] = useState<HTMLDivElement | null>(null);
  const narrow = useMediaQuery(FINDINGS_MARGIN_NARROW_MEDIA);

  const visibleFindings = useMemo(
    () => filterPrototypeFindings(mockFindings, showAllStatuses),
    [showAllStatuses],
  );

  const alignableFindings = useMemo(() => {
    const { anchored } = groupMarginFindings(visibleFindings);
    return partitionAnchoredMarginFindings(anchored, tracked).alignable;
  }, [visibleFindings, tracked]);

  const { cardHeights, observeCard } = useCardHeightMap();
  const { cardTops, laneMinHeight } = useFindingMarginLayout({
    editor,
    alignableFindings,
    tracked,
    narrow: narrow === true,
    layoutRoot,
    laneRoot,
    cardHeights,
  });

  const onPresentationChange = useCallback(
    (snapshot: {
      livePresentation: ReadonlyMap<string, FindingLivePresentation>;
      tracked: TrackedAnchor[];
      selectedFindingId: string | null;
    }) => {
      setLivePresentation(snapshot.livePresentation);
      setTracked(snapshot.tracked);
      setSelectedFindingId(snapshot.selectedFindingId);
    },
    [],
  );

  const handleCardActivate = useCallback(
    (findingId: string) => {
      if (!editor) return;
      const finding = visibleFindings.find((entry) => entry.id === findingId);
      if (!finding || !isFindingNavigable(finding, tracked)) return;
      activateFindingInEditor(editor, findingId, tracked);
    },
    [editor, visibleFindings, tracked],
  );

  useLayoutEffect(() => {
    if (!selectedFindingId) return;
    const card = document.querySelector<HTMLElement>(`[data-testid="finding-card-${selectedFindingId.slice(-3)}"]`);
    card?.scrollIntoView?.({ block: "nearest" });
  }, [selectedFindingId]);

  const setLayoutRef = useCallback((node: HTMLDivElement | null) => {
    setLayoutRoot(node);
  }, []);

  const setLaneRef = useCallback((node: HTMLDivElement | null) => {
    setLaneRoot(node);
  }, []);

  const layoutMode = narrow ? "flow" : "aligned";
  const listProps = {
    findings: visibleFindings,
    livePresentation,
    tracked,
    selectedFindingId,
    onCardActivate: handleCardActivate,
    mode: layoutMode as "flow" | "aligned",
    ...(layoutMode === "aligned"
      ? {
          cardTops,
          laneMinHeight,
          laneRef: setLaneRef,
          onCardElement: observeCard,
        }
      : {}),
  };

  return (
    <Stack gap="md">
      <Alert color="yellow">Прототип на моках — изменения не сохраняются</Alert>
      <Group gap="lg">
        <Switch
          label="Показать все статусы"
          checked={showAllStatuses}
          onChange={(event) => setShowAllStatuses(event.currentTarget.checked)}
        />
        <Switch
          label="Режим правок"
          checked={editorEditable}
          onChange={(event) => setEditorEditable(event.currentTarget.checked)}
        />
      </Group>
      <Box ref={setLayoutRef} data-testid="findings-layout" data-layout-mode={layoutMode}>
        {narrow ? (
          <Stack gap="md">
            <FindingsPrototypeEditor
              findings={visibleFindings}
              editable={editorEditable}
              onPresentationChange={onPresentationChange}
              onEditorReady={setEditor}
            />
            <FindingMarginList {...listProps} />
          </Stack>
        ) : (
          <Group align="flex-start" wrap="nowrap" gap="md">
            <Box flex={1} miw={0}>
              <FindingsPrototypeEditor
                findings={visibleFindings}
                editable={editorEditable}
                onPresentationChange={onPresentationChange}
                onEditorReady={setEditor}
              />
            </Box>
            <Stack flex={1} miw={0} gap="sm">
              <FindingMarginList {...listProps} />
            </Stack>
          </Group>
        )}
      </Box>
    </Stack>
  );
}