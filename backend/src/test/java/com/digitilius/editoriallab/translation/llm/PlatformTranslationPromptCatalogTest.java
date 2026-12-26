// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation.llm;

import org.junit.jupiter.api.Test;

class PlatformTranslationPromptCatalogTest {

    @Test
    void classpathPromptsMatchCatalogPlaceholders() {
        for (PlatformTranslationPromptDefinition def : PlatformTranslationPromptCatalog.ALL) {
            String text = PlatformTranslationPromptSeeder.loadClasspathUtf8(def.resourcePath());
            PlatformTranslationPromptSeeder.assertTemplateMatchesCatalog(text, def);
        }
    }
}