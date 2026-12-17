// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Badge, Box, Group, Paper, Stack, Switch, Text } from "@mantine/core";
import { useMemo, useState } from "react";

import {
  labelFindingSeverity,
  labelFindingStatus,
  labelFindingType,
} from "../../findings/findingLabels";
import type { Finding } from "../../findings/findingsSource";
import { mockFindings } from "../../findings/mockFindings";
import { filterPrototypeFindings } from "../../findings/prototypeFindingsFilter";
import { FindingsPrototypeEditor } from "./FindingsPrototypeEditor";

function cardNotes(finding: Finding): string[] {
  const notes: string[] = [];
  if (finding.anchors.some((anchor) => anchor.status === "lost")) notes.push("Исходное место утрачено");
  if (finding.anchors.some((anchor) => anchor.status === "relocated")) notes.push("Якорь перепривязан");
  if (finding.placeNotFound) notes.push("Место не найдено");
  else if (finding.anchors.length === 0) notes.push("К тексту в целом");
  return notes;
}

function FindingCard({ finding }: { finding: Finding }) {
  const notes = cardNotes(finding);
  return (
    <Paper withBorder p="sm" data-testid={`finding-card-${finding.id.slice(-3)}`}>
      <Stack gap={4}>
        <Text fw={600}>{finding.title}</Text>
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

export function DevFindingsPage() {
  const [showAllStatuses, setShowAllStatuses] = useState(false);
  const visibleFindings = useMemo(
    () => filterPrototypeFindings(mockFindings, showAllStatuses),
    [showAllStatuses],
  );

  return (
    <Stack gap="md">
      <Alert color="yellow">Прототип на моках — изменения не сохраняются</Alert>
      <Switch
        label="Показать все статусы"
        checked={showAllStatuses}
        onChange={(event) => setShowAllStatuses(event.currentTarget.checked)}
      />
      <Group align="flex-start" wrap="nowrap" gap="md">
        <Box flex={1} miw={0}>
          <FindingsPrototypeEditor findings={visibleFindings} />
        </Box>
        <Stack flex={1} miw={0} gap="sm">
          {visibleFindings.map((finding) => (
            <FindingCard key={finding.id} finding={finding} />
          ))}
        </Stack>
      </Group>
    </Stack>
  );
}