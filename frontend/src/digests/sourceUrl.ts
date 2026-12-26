// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

/** Hostname for display; strips a leading www. */
export function sourceHostname(sourceUrl: string): string {
  try {
    const host = new URL(sourceUrl).hostname;
    return host.replace(/^www\./i, "");
  } catch {
    return sourceUrl;
  }
}

export function isSafeHttpUrl(sourceUrl: string | undefined): sourceUrl is string {
  if (!sourceUrl) return false;
  try {
    const protocol = new URL(sourceUrl).protocol;
    return protocol === "http:" || protocol === "https:";
  } catch {
    return false;
  }
}