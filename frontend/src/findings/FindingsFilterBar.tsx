// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Group, Select, Switch, Text } from "@mantine/core";

import { labelFindingSeverity, labelFindingType } from "./findingLabels";
import type { FindingSeverity, FindingType } from "./findingsSource";

const TYPE_OPTIONS: { value: FindingType; label: string }[] = (
  [
    "typography",
    "style",
    "glossary",
    "requirement",
    "fact",
    "risk",
    "ai_signal",
    "gap",
    "comment",
  ] as const
).map((value) => ({ value, label: labelFindingType(value) }));

export function FindingsFilterBar({
  openCount,
  showAllStatuses,
  onShowAllStatusesChange,
  typeFilter,
  onTypeFilterChange,
  severityFilter,
  onSeverityFilterChange,
}: {
  openCount: number;
  showAllStatuses: boolean;
  onShowAllStatusesChange: (value: boolean) => void;
  typeFilter: FindingType | null;
  onTypeFilterChange: (value: FindingType | null) => void;
  severityFilter: FindingSeverity | null;
  onSeverityFilterChange: (value: FindingSeverity | null) => void;
}) {
  return (
    <Group gap="md" wrap="wrap" align="center">
      <Text size="sm">Открытых: {openCount}</Text>
      <Switch
        label="Показать все статусы"
        checked={showAllStatuses}
        onChange={(event) => onShowAllStatusesChange(event.currentTarget.checked)}
      />
      <Select
        label="Тип"
        data={[{ value: "", label: "Все" }, ...TYPE_OPTIONS]}
        value={typeFilter ?? ""}
        onChange={(value) => onTypeFilterChange(value ? (value as FindingType) : null)}
        allowDeselect={false}
        comboboxProps={{ withinPortal: false }}
        w={180}
      />
      <Select
        label="Важность"
        data={[
          { value: "", label: "Все" },
          { value: "mandatory", label: labelFindingSeverity("mandatory") },
          { value: "advisory", label: labelFindingSeverity("advisory") },
        ]}
        value={severityFilter ?? ""}
        onChange={(value) =>
          onSeverityFilterChange(value ? (value as FindingSeverity) : null)
        }
        allowDeselect={false}
        comboboxProps={{ withinPortal: false }}
        w={200}
      />
    </Group>
  );
}