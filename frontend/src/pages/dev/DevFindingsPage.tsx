// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Box, Group, Stack, Switch } from "@mantine/core";
import { useMemo, useState } from "react";

import type { FindingLivePresentation } from "../../findings/findingDecorations";
import { FindingMarginList } from "../../findings/FindingMarginList";
import { mockFindings } from "../../findings/mockFindings";
import { filterPrototypeFindings } from "../../findings/prototypeFindingsFilter";
import { FindingsPrototypeEditor } from "./FindingsPrototypeEditor";

export function DevFindingsPage() {
  const [showAllStatuses, setShowAllStatuses] = useState(false);
  const [livePresentation, setLivePresentation] = useState<ReadonlyMap<string, FindingLivePresentation>>(
    () => new Map(),
  );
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
          <FindingsPrototypeEditor
            findings={visibleFindings}
            onLivePresentationChange={setLivePresentation}
          />
        </Box>
        <Stack flex={1} miw={0} gap="sm">
          <FindingMarginList findings={visibleFindings} livePresentation={livePresentation} />
        </Stack>
      </Group>
    </Stack>
  );
}