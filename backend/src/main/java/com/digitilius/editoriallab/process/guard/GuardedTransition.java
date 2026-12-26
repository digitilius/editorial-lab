// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import java.util.Optional;

/** Article state transitions evaluated by {@link FindingGuard} before panel actions. */
public enum GuardedTransition {

    /** REVIEW → MEANING_CLOSED (panel: close-meaning). */
    CLOSE_MEANING,

    /** MEANING_CLOSED → READY_TO_RELEASE (panel: ready). */
    READY,

    /** READY_TO_RELEASE → PUBLISHED (panel: publish). */
    PUBLISH,

    /** REVIEW → release gate (translation panel: approve on tProofread). */
    PROOFREAD_APPROVE,

    /** READY_TO_RELEASE → publish stubs (translation panel: approve on tRelease). */
    RELEASE_APPROVE;

    /** Guard for the panel when this open user task is active. */
    public static Optional<GuardedTransition> forOpenTask(
            String processDefinitionKey, String taskDefinitionKey) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processDefinitionKey)) {
            return switch (taskDefinitionKey) {
                case TranslationCycleProcess.TASK_PROOFREAD -> Optional.of(PROOFREAD_APPROVE);
                case TranslationCycleProcess.TASK_RELEASE -> Optional.of(RELEASE_APPROVE);
                default -> Optional.empty();
            };
        }
        return switch (taskDefinitionKey) {
            case ArticleCycleProcess.TASK_REVIEW -> Optional.of(CLOSE_MEANING);
            case ArticleCycleProcess.TASK_VERIFY -> Optional.of(READY);
            default -> Optional.empty();
        };
    }

    public static Optional<GuardedTransition> forPerform(
            String processDefinitionKey, String action, String taskDefinitionKey) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processDefinitionKey)) {
            if ("approve".equals(action) && TranslationCycleProcess.TASK_PROOFREAD.equals(taskDefinitionKey)) {
                return Optional.of(PROOFREAD_APPROVE);
            }
            if ("approve".equals(action) && TranslationCycleProcess.TASK_RELEASE.equals(taskDefinitionKey)) {
                return Optional.of(RELEASE_APPROVE);
            }
            return Optional.empty();
        }
        if ("close-meaning".equals(action) && ArticleCycleProcess.TASK_REVIEW.equals(taskDefinitionKey)) {
            return Optional.of(CLOSE_MEANING);
        }
        if ("ready".equals(action) && ArticleCycleProcess.TASK_VERIFY.equals(taskDefinitionKey)) {
            return Optional.of(READY);
        }
        if ("publish".equals(action) && ArticleCycleProcess.TASK_RELEASE.equals(taskDefinitionKey)) {
            return Optional.of(PUBLISH);
        }
        return Optional.empty();
    }

    public ArticleState targetArticleState() {
        return switch (this) {
            case CLOSE_MEANING -> ArticleState.MEANING_CLOSED;
            case READY -> ArticleState.READY_TO_RELEASE;
            case PUBLISH -> ArticleState.PUBLISHED;
            case PROOFREAD_APPROVE -> ArticleState.READY_TO_RELEASE;
            case RELEASE_APPROVE -> ArticleState.PUBLISHED;
        };
    }
}
