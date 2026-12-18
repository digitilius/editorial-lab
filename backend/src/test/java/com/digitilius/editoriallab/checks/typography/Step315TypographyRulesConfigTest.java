// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.assertj.core.api.Assertions.assertThat;

class Step315TypographyRulesConfigTest {

    private final NOPLogger log = NOPLogger.NOP_LOGGER;

    @Test
    void nullAndBlankUseDefaults() {
        TypographyRulesConfig config = TypographyRulesConfigParser.parse(null, log);
        assertThat(config.quotesRu()).isTrue();
        assertThat(config.dash()).isTrue();
        assertThat(config.nbsp()).isTrue();

        assertThat(TypographyRulesConfigParser.parse("  ", log)).isEqualTo(config);
    }

    @Test
    void loneQuotesRuKeepsDashAndNbsp() {
        TypographyRulesConfig config = TypographyRulesConfigParser.parse("{\"quotes\":\"ru\"}", log);
        assertThat(config.quotesRu()).isTrue();
        assertThat(config.dash()).isTrue();
        assertThat(config.nbsp()).isTrue();
    }

    @Test
    void quotesEnDisablesQuotesRule() {
        TypographyRulesConfig config = TypographyRulesConfigParser.parse("{\"quotes\":\"en\"}", log);
        assertThat(config.quotesRu()).isFalse();
    }

    @Test
    void quotesFalseAndToggles() {
        TypographyRulesConfig config =
                TypographyRulesConfigParser.parse("{\"quotes\":false,\"dash\":false,\"nbsp\":false}", log);
        assertThat(config.quotesRu()).isFalse();
        assertThat(config.dash()).isFalse();
        assertThat(config.nbsp()).isFalse();
    }

    @Test
    void invalidJsonUsesDefaults() {
        TypographyRulesConfig config = TypographyRulesConfigParser.parse("{not json", log);
        assertThat(config.quotesRu()).isTrue();
        assertThat(config.dash()).isTrue();
        assertThat(config.nbsp()).isTrue();
    }

    @Test
    void nonObjectJsonUsesDefaults() {
        assertThat(TypographyRulesConfigParser.parse("\"array\"", log).quotesRu()).isTrue();
    }
}