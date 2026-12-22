// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.editoriallab.llm.JsonSchema;
import org.junit.jupiter.api.Test;

class PlatformWriterPromptCatalogTest {

    private final PlatformWriterSchemaLoader schemaLoader = new PlatformWriterSchemaLoader();

    @Test
    void everyCatalogEntryHasResourcePlaceholdersAndResolvableSchema() {
        for (PlatformWriterPromptDefinition definition : PlatformWriterPromptCatalog.ALL) {
            String text = PlatformWriterPromptSeeder.loadClasspathUtf8(definition.resourcePath());
            PlatformWriterPromptSeeder.assertTemplateMatchesCatalog(text, definition);

            assertThat(definition.outputSchemaBaseName()).isNotBlank();
            JsonSchema schema = schemaLoader.load(definition.outputSchemaBaseName());
            assertThat(schema.canonicalJson()).isEqualTo(
                    PlatformWriterSchemaLoader.readClasspathUtf8(definition.outputSchemaBaseName()));
        }
    }
}