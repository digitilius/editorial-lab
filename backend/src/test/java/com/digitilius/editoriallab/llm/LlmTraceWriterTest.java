// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LlmTraceWriterTest {

    @Test
    void formatRequestUsesFixedMarkers() {
        String formatted = LlmTraceWriter.formatRequest("system text", "user text");
        assertThat(formatted)
                .isEqualTo("--- system ---\nsystem text\n--- user ---\nuser text");
    }

    @Test
    void formatRequestTreatsNullAsEmpty() {
        assertThat(LlmTraceWriter.formatRequest(null, null))
                .isEqualTo("--- system ---\n\n--- user ---\n");
    }
}