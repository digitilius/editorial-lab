// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

/**
 * Names shared with the translation-cycle BPMN ({@code processes/translationCycle.bpmn}, process key
 * {@value #PROCESS_KEY}). Design source: {@code docs/process/bpms-translation.bpmn}.
 */
public final class TranslationCycleProcess {

    public static final String PROCESS_KEY = "translationCycle";
    public static final String RESOURCE = "processes/translationCycle.bpmn";
    public static final String RESOURCE_NAME = "translationCycle.bpmn";
    public static final String DEPLOYMENT_PREFIX = "translationCycle-";

    public static String deploymentNameForSha256(String sha256Hex) {
        if (sha256Hex == null || sha256Hex.length() < 12) {
            throw new IllegalArgumentException("sha256 hex must be at least 12 characters");
        }
        return DEPLOYMENT_PREFIX + sha256Hex.substring(0, 12);
    }

    public static final String TASK_PROOFREAD = "tProofread";
    public static final String TASK_RELEASE = "tRelease";

    public static final String END_PUBLISHED = "endPublished";

    public static final String VAR_ARTICLE_ID = "articleId";
    public static final String VAR_OFFICE_ID = "officeId";
    public static final String VAR_WAVE_TIMEOUT = "waveTimeout";
    public static final String VAR_PROOFREAD_DECISION = "proofreadDecision";
    public static final String VAR_RELEASE_DECISION = "releaseDecision";
    public static final String VAR_TARGET_KEY = "targetKey";

    public static final String ELEMENT_ST_DRAFT = "stDraft";
    public static final String ELEMENT_ST_REVISE = "stRevise";
    public static final String ELEMENT_ST_WAVE1 = "stWave1";
    public static final String ELEMENT_ST_EXPIRE1 = "stExpire1";

    public static final String TOPIC_TRANSLATION_DRAFT = "translation.draft";
    public static final String TOPIC_TRANSLATION_REVISE = "translation.revise";
    public static final String TOPIC_CHECKS_ENQUEUE = "checks.enqueue";
    public static final String TOPIC_CHECKS_EXPIRE = "checks.expire";
    public static final String TOPIC_PUBLISH_ARTICLE = "publish.article";
    public static final String TOPIC_GLOSSARY_APPLY = "glossary.apply";

    public static final String MESSAGE_RUNS_FINISHED = "runsFinished";

    private TranslationCycleProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case TASK_PROOFREAD -> Optional.of(WorkActionType.PROOFREAD);
            case TASK_RELEASE -> Optional.of(WorkActionType.RELEASE);
            default -> Optional.empty();
        };
    }

    public static Optional<ArticleState> stateOfActiveTask(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case TASK_PROOFREAD -> Optional.of(ArticleState.REVIEW);
            case TASK_RELEASE -> Optional.of(ArticleState.READY_TO_RELEASE);
            default -> Optional.empty();
        };
    }

    public static Optional<ArticleState> stateOfEndEvent(String endActivityId) {
        if (endActivityId == null || endActivityId.isBlank()) {
            return Optional.empty();
        }
        return switch (endActivityId) {
            case END_PUBLISHED -> Optional.of(ArticleState.PUBLISHED);
            default -> Optional.empty();
        };
    }
}
