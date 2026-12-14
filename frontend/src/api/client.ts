// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import createClient, { type Middleware } from "openapi-fetch";

import type { paths } from "./schema";

type AccessTokenProvider = () => string | null | Promise<string | null>;
type UnauthorizedHandler = (failedAuthorization: string | null) => Promise<string | null>;

let accessTokenProvider: AccessTokenProvider = () => null;
let unauthorizedHandler: UnauthorizedHandler | null = null;

const requestClones = new Map<string, Request>();

/**
 * Registers the source of the access token. Access and refresh tokens stay in memory only.
 */
export function setAccessTokenProvider(provider: AccessTokenProvider): void {
  accessTokenProvider = provider;
}

/**
 * Registers the handler for 401 responses. It receives the Authorization header value the failed
 * request was sent with and returns a fresh access token, or null when the session cannot be
 * recovered. It must be single-flight underneath: a rotated refresh token must never be reused.
 */
export function setUnauthorizedHandler(handler: UnauthorizedHandler | null): void {
  unauthorizedHandler = handler;
}

const authMiddleware: Middleware = {
  async onRequest({ request, id }) {
    requestClones.set(id, request.clone());
    const token = await accessTokenProvider();
    if (token) {
      request.headers.set("Authorization", `Bearer ${token}`);
    }
  },
  async onResponse({ request, response, id }) {
    const clone = requestClones.get(id);
    requestClones.delete(id);
    if (response.status !== 401 || !clone || !unauthorizedHandler) {
      return response;
    }
    const token = await unauthorizedHandler(request.headers.get("Authorization"));
    if (!token) {
      return response;
    }
    // The replay bypasses the middleware, so a request is replayed at most once.
    const replay = clone.clone();
    replay.headers.set("Authorization", `Bearer ${token}`);
    return fetch(replay);
  },
  onError({ id }) {
    requestClones.delete(id);
  },
};

/** Typed client for contract 5 of 5; the base URL is proxied to the backend by Vite. */
export const apiClient = createClient<paths>({
  baseUrl: "/api/v1",
  // Resolve fetch on every call instead of capturing it at module load (keeps test stubs working).
  fetch: (request) => globalThis.fetch(request),
});

apiClient.use(authMiddleware);
