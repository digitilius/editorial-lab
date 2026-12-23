// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { listExecutorOptions } from './executorMapping';

export type ExecutorOption = { value: string; label: string };

export const DATA_PROVIDER_KEY = 'editlabExecutors';

function isExecutorOptionRow(value: unknown): value is ExecutorOption {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const row = value as Record<string, unknown>;
  return typeof row.value === 'string' && typeof row.label === 'string';
}

function parseExecutorOptionsArray(value: unknown): ExecutorOption[] | null {
  if (!Array.isArray(value)) {
    return null;
  }
  const options: ExecutorOption[] = [];
  for (const row of value) {
    if (isExecutorOptionRow(row)) {
      options.push({ value: row.value, label: row.label });
    }
  }
  return options.length > 0 ? options : null;
}

/**
 * Accepts JSON from the Vaadin host, a pre-parsed array, or null/undefined.
 * Falls back to {@link listExecutorOptions} when input is missing or invalid.
 */
export function coerceExecutorOptions(input: unknown): ExecutorOption[] {
  if (input == null) {
    return listExecutorOptions();
  }

  let parsed: unknown = input;
  if (typeof input === 'string') {
    const trimmed = input.trim();
    if (trimmed === '') {
      return listExecutorOptions();
    }
    try {
      parsed = JSON.parse(trimmed) as unknown;
    } catch {
      return listExecutorOptions();
    }
  }

  return parseExecutorOptionsArray(parsed) ?? listExecutorOptions();
}

/** Adds a dynamic row when the model holds an executor value outside the static catalog. */
export function mergeUnknownOption(
  options: ExecutorOption[],
  current: string,
  unknownLabel: (value: string) => string,
): ExecutorOption[] {
  if (current !== '' && !options.some((option) => option.value === current)) {
    return [...options, { value: current, label: unknownLabel(current) }];
  }
  return options;
}
