// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

public final class DigestCycleProcess {

    public static final String PROCESS_KEY = "digestCycle";
    public static final String TASK_SELECT = "tSelect";

    private DigestCycleProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return TASK_SELECT.equals(taskDefinitionKey) ? Optional.of(WorkActionType.DIGEST_SELECT) : Optional.empty();
    }
}