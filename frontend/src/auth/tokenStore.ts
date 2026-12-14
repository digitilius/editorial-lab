// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export interface TokenSet {
  accessToken: string;
  refreshToken: string | null;
  expiresAt: number;
}

type TokenListener = () => void;

let tokens: TokenSet | null = null;
const listeners = new Set<TokenListener>();

function notify(): void {
  for (const listener of listeners) {
    listener();
  }
}

export function setTokens(next: TokenSet): void {
  tokens = next;
  notify();
}

export function clearTokens(): void {
  if (tokens === null) {
    return;
  }
  tokens = null;
  notify();
}

export function getTokens(): TokenSet | null {
  return tokens;
}

export function hasSession(): boolean {
  return tokens !== null;
}

export function isAccessTokenExpiring(skewMs = 30_000): boolean {
  return tokens !== null && tokens.expiresAt - Date.now() <= skewMs;
}

export function subscribe(listener: TokenListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
