// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Center, Loader, Stack, Text } from "@mantine/core";
import { useEffect, useRef } from "react";
import { Outlet, useLocation } from "react-router-dom";

import { useAuth } from "./AuthProvider";

export function ProtectedRoute() {
  const { status, login } = useAuth();
  const location = useLocation();
  const started = useRef(false);

  useEffect(() => {
    if (status === "authenticated") {
      // Allow a new sign-in redirect if the session is lost later (for example a failed refresh).
      started.current = false;
      return;
    }
    if (!started.current) {
      started.current = true;
      const returnTo = `${location.pathname}${location.search}${location.hash}`;
      void login(returnTo);
    }
  }, [location.hash, location.pathname, location.search, login, status]);

  if (status === "authenticated") {
    return <Outlet />;
  }

  return (
    <Center mih={200}>
      <Stack align="center" gap="sm">
        <Loader />
        <Text c="dimmed">Переходим на страницу входа…</Text>
      </Stack>
    </Center>
  );
}
