// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { fetchEventSource } from "@microsoft/fetch-event-source";

import type { components, paths } from "../api/schema";

export type SseEvent = components["schemas"]["SseEvent"];

const EVENTS_PATH = "/events" satisfies keyof paths;
export const EVENTS_URL = `/api/v1${EVENTS_PATH}`;

/** "offline" means the stream has stopped for good (the session could not be recovered). */
export type LiveConnectionState = "connecting" | "open" | "retrying" | "offline";

export class FatalError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "FatalError";
  }
}

class RetriableError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "RetriableError";
  }
}

export interface ConnectLiveEventsOptions {
  onEvent(event: SseEvent): void;
  onOpen?(wasReconnect: boolean): void;
  onStateChange?(state: LiveConnectionState): void;
  signal: AbortSignal;
  getAccessToken(): Promise<string | null>;
  recoverAccessToken(failedAuthorization: string | null): Promise<string | null>;
  fetchImpl?: typeof fetch;
  retryDelayMs?(attempt: number): number;
}

function defaultRetryDelay(attempt: number): number {
  return Math.min(30_000, 1000 * 2 ** attempt);
}

function isEventStream(contentType: string | null): boolean {
  return (contentType ?? "").toLowerCase().startsWith("text/event-stream");
}

/**
 * Connects to the SSE endpoint. A custom fetch injects the current access token on every
 * (re)connect so reconnects after token expiry use a refreshed token. The library re-sends
 * Last-Event-ID itself. The server closes the stream when the access token expires; onclose throws
 * a retriable error so the next attempt reconnects with a fresh token.
 */
export async function connectLiveEvents(options: ConnectLiveEventsOptions): Promise<void> {
  const fetchImpl = options.fetchImpl ?? fetch;
  const retryDelayMs = options.retryDelayMs ?? defaultRetryDelay;
  let attempt = 0;
  let lastAuthorization: string | null = null;
  let openedOnce = false;

  options.onStateChange?.("connecting");

  await fetchEventSource(EVENTS_URL, {
    signal: options.signal,
    openWhenHidden: true,
    // The library types `fetch` as the DOM global; our tests pass a narrower mock.
    fetch: (async (input: RequestInfo | URL, init?: RequestInit) => {
      const token = await options.getAccessToken();
      const headers = new Headers(init?.headers);
      if (token) {
        headers.set("Authorization", `Bearer ${token}`);
      } else {
        headers.delete("Authorization");
      }
      lastAuthorization = headers.get("Authorization");
      return fetchImpl(input, { ...init, headers });
    }) as typeof fetch,
    async onopen(response) {
      if (response.status === 401) {
        const recovered = await options.recoverAccessToken(lastAuthorization);
        if (recovered) {
          // Reconnect immediately; the next fetch will read the refreshed token.
          throw new RetriableError("unauthorized_recovered");
        }
        throw new FatalError("unauthorized");
      }
      if (!response.ok || !isEventStream(response.headers.get("content-type"))) {
        throw new RetriableError(`bad_response_${response.status}`);
      }
      attempt = 0;
      options.onStateChange?.("open");
      options.onOpen?.(openedOnce);
      openedOnce = true;
    },
    onmessage(message) {
      if (!message.data) return;
      try {
        const event = JSON.parse(message.data) as SseEvent;
        options.onEvent(event);
      } catch {
        // Ignore malformed events; the stream must keep running.
      }
    },
    onclose() {
      // The server closes the stream on token expiry; reconnect with a fresh token.
      throw new RetriableError("closed");
    },
    onerror(error) {
      if (error instanceof FatalError) {
        throw error;
      }
      if (options.signal.aborted) {
        throw error;
      }
      options.onStateChange?.("retrying");
      if (
        error instanceof RetriableError &&
        error.message === "unauthorized_recovered" &&
        attempt === 0
      ) {
        // The token was just refreshed after a 401: reconnect at once, but only for the first
        // failure since the last open, so a server that keeps rejecting fresh tokens gets backoff.
        attempt += 1;
        return 0;
      }
      const delay = retryDelayMs(attempt);
      attempt += 1;
      return delay;
    },
  });
}
