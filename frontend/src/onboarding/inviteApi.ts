// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import createClient from "openapi-fetch";

import { unwrap } from "../api/problem";
import type { components, paths } from "../api/schema";

export const INVITE_LOGIN_HINT_KEY = "editorial_lab_invite_login_hint";

export type InviteStatusResponse = components["schemas"]["InviteStatusResponse"];
export type AcceptInviteRequest = components["schemas"]["AcceptInviteRequest"];
export type AcceptInviteResponse = components["schemas"]["AcceptInviteResponse"];
export type PublicInviteStatus = components["schemas"]["PublicInviteStatus"];

/** Public invite endpoints only — no Bearer token and no 401 refresh replay. */
export const invitePublicClient = createClient<paths>({
  baseUrl: "/api/v1",
  fetch: (request) => globalThis.fetch(request),
});

export async function getInviteStatus(token: string): Promise<InviteStatusResponse> {
  return unwrap(
    await invitePublicClient.GET("/invites/{token}", { params: { path: { token } } }),
  );
}

export async function acceptInvite(
  token: string,
  body: AcceptInviteRequest,
): Promise<AcceptInviteResponse> {
  return unwrap(
    await invitePublicClient.POST("/invites/{token}/accept", {
      params: { path: { token } },
      body,
    }),
  );
}

export function saveInviteLoginHint(data: AcceptInviteResponse): void {
  try {
    sessionStorage.setItem(
      INVITE_LOGIN_HINT_KEY,
      JSON.stringify({ username: data.username, loginHint: data.loginHint }),
    );
  } catch {
    // Storage may be blocked in strict privacy modes; login still works without the hint.
  }
}