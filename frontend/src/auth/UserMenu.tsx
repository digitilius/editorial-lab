// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Badge, Button, Group, Text } from "@mantine/core";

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

  if (!me) {
    return null;
  }

  return (
    <Group gap="sm">
      <Text size="sm">{displayName(me)}</Text>
      {me.memberships.filter((membership) => membership.active !== false).map((membership) => (
        <Badge key={membership.id} variant="light">
          {membership.office.name} · {roleLabel[membership.role] ?? membership.role}
        </Badge>
      ))}
      <Button variant="subtle" size="compact-sm" onClick={() => void logout()}>
        Выйти
      </Button>
    </Group>
  );
}
