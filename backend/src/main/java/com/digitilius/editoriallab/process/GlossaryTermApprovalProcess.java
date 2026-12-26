// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

public final class GlossaryTermApprovalProcess {

    public static final String PROCESS_KEY = "glossaryTermApproval";
    public static final String RESOURCE = "processes/glossary-term-approval.bpmn";
    public static final String TASK_APPROVE_TERM = "tApproveTerm";
    public static final String ELEMENT_ST_APPLY = "stApply";

    public static final String VAR_ENTRY_ID = "entryId";
    public static final String VAR_OFFICE_ID = "officeId";
    public static final String VAR_TERM_DECISION = "termDecision";
    public static final String VAR_DECISION_RATIONALE = "decisionRationale";
    public static final String VAR_DECIDED_BY_MEMBERSHIP_ID = "decidedByMembershipId";
    public static final String VAR_SOURCE_TASK_ID = "sourceTaskId";

    private GlossaryTermApprovalProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return TASK_APPROVE_TERM.equals(taskDefinitionKey)
                ? Optional.of(WorkActionType.GLOSSARY_REVIEW)
                : Optional.empty();
    }
}