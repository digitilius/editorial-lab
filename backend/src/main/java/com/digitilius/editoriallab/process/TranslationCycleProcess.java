// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

public final class TranslationCycleProcess {

    public static final String PROCESS_KEY = "translationCycle";
    public static final String TASK_PROOFREAD = "tProofread";
    public static final String TASK_RELEASE = "tRelease";

    public static final String VAR_ARTICLE_ID = "articleId";
    public static final String VAR_OFFICE_ID = "officeId";
    public static final String VAR_WAVE_TIMEOUT = "waveTimeout";

    public static final String ELEMENT_ST_DRAFT = "stDraft";
    public static final String ELEMENT_ST_REVISE = "stRevise";

    public static final String TOPIC_TRANSLATION_DRAFT = "translation.draft";
    public static final String TOPIC_TRANSLATION_REVISE = "translation.revise";

    private TranslationCycleProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case TASK_PROOFREAD -> Optional.of(WorkActionType.PROOFREAD);
            case TASK_RELEASE -> Optional.of(WorkActionType.RELEASE);
            default -> Optional.empty();
        };
    }
}