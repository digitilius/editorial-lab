// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TypographyRulesConfigWriterTest {

    @Test
    void blankStoredAndDefaults_keepsNull() {
        TypographyRulesConfig defaults = new TypographyRulesConfig(true, true, true);
        assertThat(TypographyRulesConfigWriter.serialize(defaults, null, true)).isNull();
    }

    @Test
    void writesKnownFlagsAndPreservesUnknownKeys() {
        TypographyRulesConfig config = new TypographyRulesConfig(false, true, false);
        String json = TypographyRulesConfigWriter.serialize(
                config, "{\"extra\":1,\"quotes\":\"ru\"}", false);
        assertThat(json).contains("\"quotes\":false");
        assertThat(json).contains("\"dash\":true");
        assertThat(json).contains("\"nbsp\":false");
        assertThat(json).contains("\"extra\":1");
    }

    @Test
    void quotesRuWritesRuString() {
        TypographyRulesConfig config = new TypographyRulesConfig(true, false, false);
        String json = TypographyRulesConfigWriter.serialize(config, "", false);
        assertThat(json).contains("\"quotes\":\"ru\"");
    }
}