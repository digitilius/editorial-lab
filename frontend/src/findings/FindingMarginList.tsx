// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Badge, Box, Group, Paper, Stack, Text } from "@mantine/core";
import {
  type CSSProperties,
  type KeyboardEvent,
  type MouseEvent,
  type ReactNode,
  type Ref,
  useCallback,
  useMemo,
} from "react";

import { partitionAnchoredMarginFindings } from "./marginCardLayout";
import type { FindingLivePresentation } from "./findingDecorations";
import {
  labelFindingSeverity,
  labelFindingStatus,
  labelFindingType,
} from "./findingLabels";
import type { Finding } from "./findingsSource";
import { isFindingNavigable } from "./findingSelection";
import type { TrackedAnchor } from "./liveAnchorTracking";

const SELECTED_CARD_OUTLINE: CSSProperties = {
  outline: "2px solid #1976d2",
  outlineOffset: 1,
};

export type MarginFindingGroups = {
  anchored: Finding[];
  documentScope: Finding[];
  placeNotFound: Finding[];
};

export function groupMarginFindings(findings: readonly Finding[]): MarginFindingGroups {
  const anchored: Finding[] = [];
  const documentScope: Finding[] = [];
  const placeNotFound: Finding[] = [];
  for (const finding of findings) {
    if (finding.anchors.length > 0) anchored.push(finding);
    else if (finding.placeNotFound) placeNotFound.push(finding);
    else documentScope.push(finding);
  }
  return { anchored, documentScope, placeNotFound };
}

export function marginCardNotes(finding: Finding, live: FindingLivePresentation | undefined): string[] {
  const notes: string[] = [];
  if (live === "changed") notes.push("Фрагмент изменён");
  else if (live === "partial") notes.push("Изменена часть фрагментов");
  if (finding.anchors.some((anchor) => anchor.status === "lost")) notes.push("Исходное место утрачено");
  if (finding.anchors.some((anchor) => anchor.status === "relocated")) notes.push("Якорь перепривязан");
  if (finding.needsRecheck === true) notes.push("Требует перепроверки");
  return notes;
}

function stopInteractiveBubble(event: KeyboardEvent | MouseEvent) {
  event.stopPropagation();
}

function InteractiveCardSlot({ children }: { children: ReactNode }) {
  return (
    <Box onClick={stopInteractiveBubble} onKeyDown={stopInteractiveBubble}>
      {children}
    </Box>
  );
}

function FindingMarginCard({
  finding,
  live,
  tracked,
  selectedFindingId,
  onCardActivate,
  onElement,
  style,
  renderCardLeading,
  renderCardFooter,
}: {
  finding: Finding;
  live?: FindingLivePresentation;
  tracked: readonly TrackedAnchor[];
  selectedFindingId?: string | null;
  onCardActivate?: (id: string) => void;
  onElement?: (id: string, el: HTMLDivElement | null) => void;
  style?: CSSProperties;
  renderCardLeading?: (finding: Finding) => ReactNode;
  renderCardFooter?: (finding: Finding) => ReactNode;
}) {
  const notes = marginCardNotes(finding, live);
  const faded = live === "changed";
  const navigable = isFindingNavigable(finding, tracked);
  const selected = selectedFindingId === finding.id;
  const mergedStyle = selected ? { ...style, ...SELECTED_CARD_OUTLINE } : style;
  // Stable ref callback: an inline one is re-attached on every render and restarts height observation.
  const findingId = finding.id;
  const setElement = useCallback(
    (el: HTMLDivElement | null) => onElement?.(findingId, el),
    [onElement, findingId],
  );
  const activate = useCallback(() => onCardActivate?.(findingId), [onCardActivate, findingId]);
  const leading = renderCardLeading?.(finding);
  const footer = renderCardFooter?.(finding);
  const onKeyDown = useCallback(
    (event: KeyboardEvent) => {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        activate();
      }
    },
    [activate],
  );
  return (
    <Paper
      ref={onElement ? setElement : undefined}
      withBorder
      p="sm"
      opacity={faded ? 0.55 : 1}
      style={mergedStyle}
      data-testid={`finding-card-${finding.id.slice(-3)}`}
      data-faded={faded ? "true" : "false"}
      data-selected={selected ? "true" : undefined}
      role={navigable ? "button" : undefined}
      tabIndex={navigable ? 0 : undefined}
      aria-pressed={navigable ? selected : undefined}
      aria-label={navigable ? `Находка: ${finding.title}` : undefined}
      onClick={navigable ? activate : undefined}
      onKeyDown={navigable ? onKeyDown : undefined}
    >
      {leading ? (
        <Group align="flex-start" wrap="nowrap" gap="sm">
          <InteractiveCardSlot>{leading}</InteractiveCardSlot>
          <Stack gap={4} style={{ flex: 1, minWidth: 0 }}>
            <Text fw={600}>{finding.title}</Text>
            <Text size="sm" c="dimmed">
              {finding.explanation}
            </Text>
            <Group gap="xs">
              <Badge variant="light">{labelFindingType(finding.type)}</Badge>
              <Badge variant="outline">{labelFindingSeverity(finding.severity)}</Badge>
              <Badge variant="dot">{labelFindingStatus(finding.status)}</Badge>
            </Group>
            {notes.map((note) => (
              <Text key={note} size="sm" c="dimmed">
                {note}
              </Text>
            ))}
            {footer ? <InteractiveCardSlot>{footer}</InteractiveCardSlot> : null}
          </Stack>
        </Group>
      ) : (
        <Stack gap={4}>
          <Text fw={600}>{finding.title}</Text>
          <Text size="sm" c="dimmed">
            {finding.explanation}
          </Text>
          <Group gap="xs">
            <Badge variant="light">{labelFindingType(finding.type)}</Badge>
            <Badge variant="outline">{labelFindingSeverity(finding.severity)}</Badge>
            <Badge variant="dot">{labelFindingStatus(finding.status)}</Badge>
          </Group>
          {notes.map((note) => (
            <Text key={note} size="sm" c="dimmed">
              {note}
            </Text>
          ))}
          {footer ? <InteractiveCardSlot>{footer}</InteractiveCardSlot> : null}
        </Stack>
      )}
    </Paper>
  );
}

function MarginSection({
  title,
  testId,
  findings,
  livePresentation,
  tracked,
  selectedFindingId,
  onCardActivate,
  renderCardLeading,
  renderCardFooter,
}: {
  title: string;
  testId: string;
  findings: Finding[];
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
  tracked: readonly TrackedAnchor[];
  selectedFindingId?: string | null;
  onCardActivate?: (id: string) => void;
  renderCardLeading?: (finding: Finding) => ReactNode;
  renderCardFooter?: (finding: Finding) => ReactNode;
}) {
  if (findings.length === 0) return null;
  return (
    <Stack gap="sm">
      <Text fw={600} role="heading" data-testid={testId}>
        {title}
      </Text>
      {findings.map((finding) => (
        <FindingMarginCard
          key={finding.id}
          finding={finding}
          live={livePresentation.get(finding.id)}
          tracked={tracked}
          selectedFindingId={selectedFindingId}
          onCardActivate={onCardActivate}
          renderCardLeading={renderCardLeading}
          renderCardFooter={renderCardFooter}
        />
      ))}
    </Stack>
  );
}

export type FindingMarginListProps = {
  findings: readonly Finding[];
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
  mode?: "flow" | "aligned";
  tracked?: readonly TrackedAnchor[];
  selectedFindingId?: string | null;
  onCardActivate?: (id: string) => void;
  cardTops?: ReadonlyMap<string, number>;
  laneMinHeight?: number;
  laneRef?: Ref<HTMLDivElement>;
  onCardElement?: (id: string, el: HTMLDivElement | null) => void;
  renderCardLeading?: (finding: Finding) => ReactNode;
  renderCardFooter?: (finding: Finding) => ReactNode;
};

export function FindingMarginList({
  findings,
  livePresentation,
  mode = "flow",
  tracked = [],
  selectedFindingId = null,
  onCardActivate,
  cardTops,
  laneMinHeight = 0,
  laneRef,
  onCardElement,
  renderCardLeading,
  renderCardFooter,
}: FindingMarginListProps) {
  const groups = groupMarginFindings(findings);
  const anchoredPartition = useMemo(
    () => partitionAnchoredMarginFindings(groups.anchored, tracked),
    [groups.anchored, tracked],
  );

  if (mode === "flow") {
    return (
      <Stack gap="sm">
        {groups.anchored.map((finding) => (
          <FindingMarginCard
            key={finding.id}
            finding={finding}
            live={livePresentation.get(finding.id)}
            tracked={tracked}
            selectedFindingId={selectedFindingId}
            onCardActivate={onCardActivate}
            renderCardLeading={renderCardLeading}
            renderCardFooter={renderCardFooter}
          />
        ))}
        <MarginSection
          title="К тексту в целом"
          testId="margin-section-document"
          findings={groups.documentScope}
          livePresentation={livePresentation}
          tracked={tracked}
          selectedFindingId={selectedFindingId}
          onCardActivate={onCardActivate}
          renderCardLeading={renderCardLeading}
          renderCardFooter={renderCardFooter}
        />
        <MarginSection
          title="Место не найдено"
          testId="margin-section-place-not-found"
          findings={groups.placeNotFound}
          livePresentation={livePresentation}
          tracked={tracked}
          selectedFindingId={selectedFindingId}
          onCardActivate={onCardActivate}
          renderCardLeading={renderCardLeading}
          renderCardFooter={renderCardFooter}
        />
      </Stack>
    );
  }

  return (
    <Stack gap="sm">
      <Box
        ref={laneRef}
        data-testid="findings-margin-lane"
        style={{ position: "relative", minHeight: laneMinHeight > 0 ? laneMinHeight : undefined }}
      >
        {anchoredPartition.alignable.map((finding) => (
          <FindingMarginCard
            key={finding.id}
            finding={finding}
            live={livePresentation.get(finding.id)}
            tracked={tracked}
            selectedFindingId={selectedFindingId}
            onCardActivate={onCardActivate}
            onElement={onCardElement}
            renderCardLeading={renderCardLeading}
            renderCardFooter={renderCardFooter}
            style={{
              position: "absolute",
              left: 0,
              right: 0,
              top: cardTops?.get(finding.id) ?? 0,
            }}
          />
        ))}
      </Box>
      {anchoredPartition.detached.map((finding) => (
        <FindingMarginCard
          key={finding.id}
          finding={finding}
          live={livePresentation.get(finding.id)}
          tracked={tracked}
          selectedFindingId={selectedFindingId}
          onCardActivate={onCardActivate}
          renderCardLeading={renderCardLeading}
          renderCardFooter={renderCardFooter}
        />
      ))}
      <MarginSection
        title="К тексту в целом"
        testId="margin-section-document"
        findings={groups.documentScope}
        livePresentation={livePresentation}
        tracked={tracked}
        selectedFindingId={selectedFindingId}
        onCardActivate={onCardActivate}
        renderCardLeading={renderCardLeading}
        renderCardFooter={renderCardFooter}
      />
      <MarginSection
        title="Место не найдено"
        testId="margin-section-place-not-found"
        findings={groups.placeNotFound}
        livePresentation={livePresentation}
        tracked={tracked}
        selectedFindingId={selectedFindingId}
        onCardActivate={onCardActivate}
        renderCardLeading={renderCardLeading}
        renderCardFooter={renderCardFooter}
      />
    </Stack>
  );
}