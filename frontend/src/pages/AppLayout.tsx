// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { AppShell, Badge, Group, NavLink, Stack, Text } from "@mantine/core";
import { Link, Outlet, useLocation } from "react-router-dom";

import { useMe, UserMenu } from "../auth";
import { firstActiveOfficeId } from "../digests/officeAccess";
import { OnboardingRedirect } from "../onboarding/OnboardingRedirect";
import { isSoloMode } from "../office/workMode";
import { useLiveEvents, type LiveConnectionState } from "../events/useLiveEvents";

function connectionBadge(state: LiveConnectionState) {
  if (state === "offline") {
    return (
      <Badge color="red" variant="light" size="sm">
        Нет связи
      </Badge>
    );
  }
  if (state === "open") {
    return (
      <Badge color="green" variant="light" size="sm">
        Онлайн
      </Badge>
    );
  }
  return (
    <Badge color="gray" variant="light" size="sm">
      Подключение…
    </Badge>
  );
}

/** Protected app shell: navbar + live event subscription. Rendered only when signed in. */
export function AppLayout() {
  const location = useLocation();
  const connectionState = useLiveEvents();
  const { data: me } = useMe();
  const solo = isSoloMode(me);
  const digestsOfficeId = solo ? undefined : firstActiveOfficeId(me);
  const glossaryOfficeId = solo ? undefined : firstActiveOfficeId(me);
  const digestsActive =
    location.pathname.startsWith("/offices/") && location.pathname.includes("/digests");
  const glossaryActive =
    location.pathname.startsWith("/offices/") && location.pathname.includes("/glossary");

  return (
    <AppShell header={{ height: 56 }} navbar={{ width: 220, breakpoint: "sm" }} padding="md">
      <AppShell.Header>
        <Group h="100%" px="md" justify="space-between">
          <Text fw={700} size="lg">
            Editorial Lab
          </Text>
          <UserMenu />
        </Group>
      </AppShell.Header>
      <AppShell.Navbar p="xs">
        <AppShell.Section grow>
          <Stack gap={4}>
            <NavLink component={Link} to="/" label="Мои действия" active={location.pathname === "/"} />
            <NavLink
              component={Link}
              to="/articles"
              label="Материалы"
              active={location.pathname.startsWith("/articles")}
            />
            {digestsOfficeId ? (
              <NavLink
                component={Link}
                to={`/offices/${digestsOfficeId}/digests`}
                label="Дайджесты"
                active={digestsActive}
              />
            ) : null}
            {glossaryOfficeId ? (
              <NavLink
                component={Link}
                to={`/offices/${glossaryOfficeId}/glossary`}
                label="Глоссарий"
                active={glossaryActive}
              />
            ) : null}
          </Stack>
        </AppShell.Section>
        <AppShell.Section>{connectionBadge(connectionState)}</AppShell.Section>
      </AppShell.Navbar>
      <AppShell.Main>
        <OnboardingRedirect />
        <Outlet />
      </AppShell.Main>
    </AppShell>
  );
}
