// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export const authConfig = {
  clientId: import.meta.env.VITE_OAUTH_CLIENT_ID ?? "editorial-lab-spa",
  scope: "api",
  authorizePath: "/oauth2/authorize",
  tokenPath: "/oauth2/token",
  revokePath: "/oauth2/revoke",
  callbackPath: "/oauth2/callback",
} as const;

export function redirectUri(): string {
  return window.location.origin + authConfig.callbackPath;
}
