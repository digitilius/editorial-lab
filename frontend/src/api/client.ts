// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import createClient, { type Middleware } from "openapi-fetch";

import type { paths } from "./schema";

type AccessTokenProvider = () => string | null;

let accessTokenProvider: AccessTokenProvider = () => null;

/**
 * Registers the source of the access token. The real OAuth2 provider arrives in issue 1.8.2;
 * tokens are kept in memory only.
 */
export function setAccessTokenProvider(provider: AccessTokenProvider): void {
  accessTokenProvider = provider;
}

const authMiddleware: Middleware = {
  onRequest({ request }) {
    const token = accessTokenProvider();
    if (token) {
      request.headers.set("Authorization", `Bearer ${token}`);
    }
  },
};

/** Typed client for contract 5 of 5; the base URL is proxied to the backend by Vite. */
export const apiClient = createClient<paths>({ baseUrl: "/api/v1" });

apiClient.use(authMiddleware);
