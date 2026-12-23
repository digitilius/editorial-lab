// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BpmnLineDiffTest {

    @Test
    void identicalTextsReturnNoDifferencesMessage() {
        assertThat(BpmnLineDiff.unified("a\nb\n", "a\nb\n")).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);
        assertThat(BpmnLineDiff.unified("", "")).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);
    }

    @Test
    void normalizesCrLfBeforeComparing() {
        assertThat(BpmnLineDiff.unified("a\r\nb", "a\nb")).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);
    }

    @Test
    void emitsUnifiedPrefixesForChanges() {
        String left = "line1\nline2\nline3\n";
        String right = "line1\nline2-changed\nline4\n";
        String diff = BpmnLineDiff.unified(left, right);

        assertThat(diff).contains(" line1");
        assertThat(diff).contains("-line2");
        assertThat(diff).contains("+line2-changed");
        assertThat(diff).contains("-line3");
        assertThat(diff).contains("+line4");
    }

    @Test
    void handlesEmptyToNonEmpty() {
        String diff = BpmnLineDiff.unified("", "only\n");
        assertThat(diff).contains("+only");
        assertThat(diff).isNotEqualTo(BpmnLineDiff.NO_DIFFERENCES);
    }
}
