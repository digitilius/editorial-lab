// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Badge, Button, Group, SegmentedControl, Stack, Text } from "@mantine/core";

import { isEditorInOffice } from "../digests/officeAccess";
import { effectiveWorkMode, resolveOfficeId, type WorkMode } from "../office/workMode";
import { usePatchOfficeWorkMode } from "../office/usePatchOfficeWorkMode";
import { useAuth } from "./AuthProvider";
import { useMe } from "./useMe";

function displayName(me: { firstName?: string | null; lastName?: string | null; username?: string | null }): string {
  const parts = [me.firstName, me.lastName].filter((part): part is string => Boolean(part && part.trim()));
  if (parts.length > 0) {
    return parts.join(" ");
  }
  return me.username ?? "";
}

const roleLabel: Record<string, string> = {
  author: "автор",
  editor: "редактор",
};

export function UserMenu() {
  const { status, logout } = useAuth();
  const { data: me } = useMe(status === "authenticated");
  const officeId = resolveOfficeId(me);
  const patchWorkMode = usePatchOfficeWorkMode(officeId ?? "");

  if (!me) {
    return null;
  }

  const showWorkModeSwitch = officeId != null && isEditorInOffice(me, officeId);
  const workMode = effectiveWorkMode(me, officeId);

  function onWorkModeChange(value: string) {
    if (!officeId) {
      return;
    }
    void patchWorkMode.mutateAsync({ workMode: value as WorkMode });
  }

  return (
    <Group gap="sm">
      <Text size="sm">{displayName(me)}</Text>
      {me.memberships.filter((membership) => membership.active !== false).map((membership) => (
        <Badge key={membership.id} variant="light">
          {membership.office.name} · {roleLabel[membership.role] ?? membership.role}
        </Badge>
      ))}
      {showWorkModeSwitch ? (
        <Stack gap={2}>
          <Text size="xs" c="dimmed">
            Режим работы
          </Text>
          <SegmentedControl
            size="xs"
            value={workMode}
            disabled={patchWorkMode.isPending}
            onChange={onWorkModeChange}
            data={[
              { value: "SOLO", label: "Один" },
              { value: "TEAM", label: "Команда" },
            ]}
          />
        </Stack>
      ) : null}
      <Button variant="subtle" size="compact-sm" onClick={() => void logout()}>
        Выйти
      </Button>
    </Group>
  );
}