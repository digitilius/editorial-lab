// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PromptPurposeTest {

    @Test
    void translationRoundTripsThroughFromId() {
        assertThat(PromptPurpose.fromId("translation")).isEqualTo(PromptPurpose.TRANSLATION);
        assertThat(PromptPurpose.TRANSLATION.getId()).isEqualTo("translation");
    }
}