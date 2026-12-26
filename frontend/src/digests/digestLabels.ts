// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

export type DigestStatus = components["schemas"]["DigestStatus"];
export type TranslationMode = components["schemas"]["TranslationMode"];

export const digestStatusLabel: Record<DigestStatus, string> = {
  COLLECTING: "Сбор",
  SELECTION: "Отбор",
  COMPLETED: "Завершён",
};

export const digestStatusColor: Record<DigestStatus, string> = {
  COLLECTING: "blue",
  SELECTION: "yellow",
  COMPLETED: "green",
};

export const translationModeLabel: Record<TranslationMode, string> = {
  full: "Полный перевод",
  summary: "Конспект",
};

const dateFormatter = new Intl.DateTimeFormat("ru-RU");
const dateTimeFormatter = new Intl.DateTimeFormat("ru-RU", {
  dateStyle: "short",
  timeStyle: "short",
});

export function formatDigestDate(value: string | undefined): string {
  if (!value) return "—";
  const parsed = Date.parse(value);
  if (Number.isNaN(parsed)) return value;
  return dateFormatter.format(new Date(parsed));
}

export function formatDigestPeriod(
  periodStart: string | undefined,
  periodEnd: string | undefined,
): string {
  if (!periodStart && !periodEnd) return "—";
  const start = periodStart ? formatDigestDate(periodStart) : "—";
  const end = periodEnd ? formatDigestDate(periodEnd) : "—";
  return `${start} — ${end}`;
}

export function formatCreatedAt(value: string): string {
  const parsed = Date.parse(value);
  if (Number.isNaN(parsed)) return value;
  return dateTimeFormatter.format(new Date(parsed));
}