// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

export type DictionaryEntry = components["schemas"]["DictionaryEntry"];

const CUSTOM_VARIANT_VALUE = "__custom__";

export type GlossaryVariantOption = {
  value: string;
  label: string;
};

export function glossaryVariantOptions(entry: DictionaryEntry): GlossaryVariantOption[] {
  const seen = new Set<string>();
  const options: GlossaryVariantOption[] = [];

  const add = (text: string | undefined, labelPrefix?: string) => {
    const trimmed = text?.trim();
    if (!trimmed || seen.has(trimmed.toLowerCase())) return;
    seen.add(trimmed.toLowerCase());
    const label = labelPrefix ? `${labelPrefix}: ${trimmed}` : trimmed;
    options.push({ value: trimmed, label });
  };

  add(entry.preferred ?? undefined, "Предпочтительный");
  for (const variant of entry.variants ?? []) {
    add(variant);
  }
  add(entry.term, "Термин (EN)");

  options.push({ value: CUSTOM_VARIANT_VALUE, label: "Другой вариант" });
  return options;
}

export function isCustomVariantValue(value: string): boolean {
  return value === CUSTOM_VARIANT_VALUE;
}

export function resolveChosenPreferred(
  selectedValue: string,
  customText: string,
): string | null {
  if (!selectedValue) return null;
  if (isCustomVariantValue(selectedValue)) {
    const trimmed = customText.trim();
    return trimmed.length > 0 ? trimmed : null;
  }
  return selectedValue;
}

export function initialVariantSelection(entry: DictionaryEntry): string {
  const preferred = entry.preferred?.trim();
  if (preferred) return preferred;
  const firstVariant = entry.variants?.find((v) => v.trim().length > 0);
  if (firstVariant) return firstVariant.trim();
  return entry.term.trim();
}