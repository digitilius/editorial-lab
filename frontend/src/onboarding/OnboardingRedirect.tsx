// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Navigate, useLocation } from "react-router-dom";

import { useMe } from "../auth/useMe";

/** Sends users with pending onboarding to the wizard unless they are already on `/onboarding`. */
export function OnboardingRedirect() {
  const location = useLocation();
  const { data: me, isPending } = useMe();

  if (isPending || !me) {
    return null;
  }

  if (me.onboarding?.state !== "PENDING") {
    return null;
  }

  if (location.pathname === "/onboarding") {
    return null;
  }

  return <Navigate to="/onboarding" replace />;
}