// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "../api/schema";

type Article = components["schemas"]["Article"];

export function isTranslationArticle(article: Article): boolean {
  return article.translationMode != null;
}