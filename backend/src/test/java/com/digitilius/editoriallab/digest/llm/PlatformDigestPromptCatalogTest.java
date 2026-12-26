// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class PlatformDigestPromptCatalogTest {

    @Test
    void catalogMatchesPromptTemplateAndSchemaLoads() {
        PlatformDigestPromptDefinition def = PlatformDigestPromptCatalog.ALL.getFirst();
        String text = PlatformDigestPromptSeeder.loadClasspathUtf8(def.resourcePath());
        PlatformDigestPromptSeeder.assertTemplateMatchesCatalog(text, def);
        assertThat(DigestSchemaLoader.readClasspathUtf8(def.outputSchemaBaseName())).contains("\"items\"");
    }

    @Test
    void schemaIsValidJson() {
        assertThatCode(() -> DigestSchemaLoader.readClasspathUtf8("digest-item-enrich-batch"))
                .doesNotThrowAnyException();
    }
}