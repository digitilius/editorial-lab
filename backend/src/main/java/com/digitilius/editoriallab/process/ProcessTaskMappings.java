// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;
import org.springframework.lang.Nullable;

import java.util.Optional;

/** Resolves {@link WorkActionType} from a process definition key and a user task definition key. */
public final class ProcessTaskMappings {

    private ProcessTaskMappings() {
    }

    public static Optional<WorkActionType> actionTypeOf(
            @Nullable String processDefinitionKey,
            @Nullable String taskDefinitionKey) {
        if (processDefinitionKey == null || taskDefinitionKey == null) {
            return Optional.empty();
        }
        return switch (processDefinitionKey) {
            case ArticleCycleProcess.PROCESS_KEY -> ArticleCycleProcess.actionTypeOf(taskDefinitionKey);
            case DigestCycleProcess.PROCESS_KEY -> DigestCycleProcess.actionTypeOf(taskDefinitionKey);
            case TranslationCycleProcess.PROCESS_KEY -> TranslationCycleProcess.actionTypeOf(taskDefinitionKey);
            case GlossaryTermApprovalProcess.PROCESS_KEY -> GlossaryTermApprovalProcess.actionTypeOf(taskDefinitionKey);
            default -> Optional.empty();
        };
    }
}