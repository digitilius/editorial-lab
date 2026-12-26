// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

type Dictionary = components["schemas"]["Dictionary"];

export function pickGlossaryDictionary(dictionaries: Dictionary[] | undefined): Dictionary | null {
  if (!dictionaries?.length) return null;
  const defaultGlossary = dictionaries.find((d) => d.kind === "glossary" && d.isDefault === true);
  if (defaultGlossary) return defaultGlossary;
  return dictionaries.find((d) => d.kind === "glossary") ?? null;
}