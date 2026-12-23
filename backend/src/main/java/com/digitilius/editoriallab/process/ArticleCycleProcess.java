// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

/**
 * Names shared with the article-cycle BPMN ({@code processes/article-cycle.bpmn}, process key
 * {@value #PROCESS_KEY}). The BPMN source of truth for design is {@code docs/process/article-cycle.bpmn};
 * the classpath copy is what the core deploys.
 */
public final class ArticleCycleProcess {

    public static final String PROCESS_KEY = "mvpArticleCycle";
    public static final String RESOURCE = "processes/article-cycle.bpmn";
    public static final String RESOURCE_NAME = "article-cycle.bpmn";
    public static final String DEPLOYMENT_PREFIX = "article-cycle-";

    /** Engine deployment name for a stored process version SHA-256 digest (hex). */
    public static String deploymentNameForSha256(String sha256Hex) {
        if (sha256Hex == null || sha256Hex.length() < 12) {
            throw new IllegalArgumentException("sha256 hex must be at least 12 characters");
        }
        return DEPLOYMENT_PREFIX + sha256Hex.substring(0, 12);
    }

    public static final String TASK_WRITER = "tWriter";
    public static final String TASK_DRAFT = "tDraft";
    public static final String TASK_REVIEW = "tReview";
    public static final String TASK_VERIFY = "tVerify";
    public static final String TASK_RELEASE = "tRelease";

    public static final String END_PUBLISHED = "endPublished";
    public static final String END_REJECTED = "endRejected";
    public static final String LEGACY_END_FIRST_SLICE = "end";

    public static final String VAR_ARTICLE_ID = "articleId";
    public static final String VAR_AUTHOR_ID = "authorId";
    public static final String VAR_OFFICE_ID = "officeId";
    public static final String VAR_WAVE_TIMEOUT = "waveTimeout";
    public static final String VAR_WRITER_MODE = "writerMode";
    public static final String VAR_WRITER_ID = "writerId";
    public static final String WRITER_MODE_TRUE = "true";
    public static final String VAR_REVIEW_DECISION = "reviewDecision";

    public static final String ELEMENT_ST_WAVE1 = "stWave1";
    public static final String ELEMENT_ST_WAVE2 = "stWave2";
    public static final String ELEMENT_ST_EXPIRE1 = "stExpire1";

    public static final String TOPIC_CHECKS_ENQUEUE = "checks.enqueue";
    public static final String TOPIC_CHECKS_EXPIRE = "checks.expire";

    public static final String MESSAGE_RUNS_FINISHED = "runsFinished";
    public static final String MESSAGE_REJECT_REQUESTED = "rejectRequested";

    /** Pure mapping for unit tests and {@link TaskProjection}. */
    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case TASK_WRITER -> Optional.of(WorkActionType.WRITE);
            case TASK_DRAFT -> Optional.of(WorkActionType.SELF_CHECK);
            case TASK_REVIEW -> Optional.of(WorkActionType.REVIEW);
            case TASK_VERIFY -> Optional.of(WorkActionType.CLOSE_MEANING);
            case TASK_RELEASE -> Optional.of(WorkActionType.RELEASE);
            default -> Optional.empty();
        };
    }

    public static Optional<ArticleState> stateOfActiveTask(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case TASK_WRITER -> Optional.of(ArticleState.ASSIGNMENT);
            case TASK_DRAFT -> Optional.of(ArticleState.DRAFT);
            case TASK_REVIEW -> Optional.of(ArticleState.REVIEW);
            case TASK_VERIFY -> Optional.of(ArticleState.MEANING_CLOSED);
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
            case END_REJECTED -> Optional.of(ArticleState.REJECTED);
            case LEGACY_END_FIRST_SLICE -> Optional.of(ArticleState.MEANING_CLOSED);
            default -> Optional.empty();
        };
    }

    private ArticleCycleProcess() {
    }
}
