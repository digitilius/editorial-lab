// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export interface PendingLogin {
  state: string;
  codeVerifier: string;
  returnTo: string;
}

const STORAGE_KEY = "editorial-lab.pending-login";

function isPendingLogin(value: unknown): value is PendingLogin {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const record = value as Record<string, unknown>;
  return (
    typeof record.state === "string" &&
    typeof record.codeVerifier === "string" &&
    typeof record.returnTo === "string"
  );
}

export function savePendingLogin(pending: PendingLogin): void {
  sessionStorage.setItem(STORAGE_KEY, JSON.stringify(pending));
}

export function takePendingLogin(): PendingLogin | null {
  const raw = sessionStorage.getItem(STORAGE_KEY);
  if (raw === null) {
    return null;
  }
  sessionStorage.removeItem(STORAGE_KEY);
  try {
    const parsed: unknown = JSON.parse(raw);
    return isPendingLogin(parsed) ? parsed : null;
  } catch {
    return null;
  }
}
