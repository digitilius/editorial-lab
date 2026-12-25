// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

public final class GlossaryTermApprovalProcess {

    public static final String PROCESS_KEY = "glossaryTermApproval";
    public static final String TASK_APPROVE_TERM = "tApproveTerm";

    private GlossaryTermApprovalProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return TASK_APPROVE_TERM.equals(taskDefinitionKey)
                ? Optional.of(WorkActionType.GLOSSARY_REVIEW)
                : Optional.empty();
    }
}