// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Badge, Box, Group, Paper, Stack, Text } from "@mantine/core";
import { type CSSProperties, type Ref, useCallback, useMemo } from "react";

import { partitionAnchoredMarginFindings } from "./marginCardLayout";
import type { FindingLivePresentation } from "./findingDecorations";
import {
  labelFindingSeverity,
  labelFindingStatus,
  labelFindingType,
} from "./findingLabels";
import type { Finding } from "./findingsSource";
import type { TrackedAnchor } from "./liveAnchorTracking";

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

function FindingMarginCard({
  finding,
  live,
  onElement,
  style,
}: {
  finding: Finding;
  live?: FindingLivePresentation;
  onElement?: (id: string, el: HTMLDivElement | null) => void;
  style?: CSSProperties;
}) {
  const notes = marginCardNotes(finding, live);
  const faded = live === "changed";
  // Stable ref callback: an inline one is re-attached on every render and restarts height observation.
  const findingId = finding.id;
  const setElement = useCallback(
    (el: HTMLDivElement | null) => onElement?.(findingId, el),
    [onElement, findingId],
  );
  return (
    <Paper
      ref={onElement ? setElement : undefined}
      withBorder
      p="sm"
      opacity={faded ? 0.55 : 1}
      style={style}
      data-testid={`finding-card-${finding.id.slice(-3)}`}
      data-faded={faded ? "true" : "false"}
    >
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
      </Stack>
    </Paper>
  );
}

function MarginSection({
  title,
  testId,
  findings,
  livePresentation,
}: {
  title: string;
  testId: string;
  findings: Finding[];
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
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
  cardTops?: ReadonlyMap<string, number>;
  laneMinHeight?: number;
  laneRef?: Ref<HTMLDivElement>;
  onCardElement?: (id: string, el: HTMLDivElement | null) => void;
};

export function FindingMarginList({
  findings,
  livePresentation,
  mode = "flow",
  tracked = [],
  cardTops,
  laneMinHeight = 0,
  laneRef,
  onCardElement,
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
          />
        ))}
        <MarginSection
          title="К тексту в целом"
          testId="margin-section-document"
          findings={groups.documentScope}
          livePresentation={livePresentation}
        />
        <MarginSection
          title="Место не найдено"
          testId="margin-section-place-not-found"
          findings={groups.placeNotFound}
          livePresentation={livePresentation}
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
            onElement={onCardElement}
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
        />
      ))}
      <MarginSection
        title="К тексту в целом"
        testId="margin-section-document"
        findings={groups.documentScope}
        livePresentation={livePresentation}
      />
      <MarginSection
        title="Место не найдено"
        testId="margin-section-place-not-found"
        findings={groups.placeNotFound}
        livePresentation={livePresentation}
      />
    </Stack>
  );
}