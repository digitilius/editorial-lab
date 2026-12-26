// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ArticleState;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TranslationCycleProcessTest {

    @Test
    void stateMappings() {
        assertThat(TranslationCycleProcess.stateOfActiveTask(TranslationCycleProcess.TASK_PROOFREAD))
                .contains(ArticleState.REVIEW);
        assertThat(TranslationCycleProcess.stateOfActiveTask(TranslationCycleProcess.TASK_RELEASE))
                .contains(ArticleState.READY_TO_RELEASE);
        assertThat(TranslationCycleProcess.stateOfEndEvent(TranslationCycleProcess.END_PUBLISHED))
                .contains(ArticleState.PUBLISHED);
    }
}