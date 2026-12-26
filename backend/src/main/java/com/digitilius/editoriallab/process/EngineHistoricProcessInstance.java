// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

import java.time.Instant;

/**
 * A process instance from the engine history, running or finished; {@code endTime} is set once it ends.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineHistoricProcessInstance(String id,
                                            @Nullable String businessKey,
                                            @Nullable String tenantId,
                                            @Nullable String processDefinitionKey,
                                            @Nullable String processDefinitionId,
                                            @Nullable Instant endTime,
                                            @Nullable String endActivityId,
                                            @Nullable String deleteReason) {

    public boolean finished() {
        return endTime != null;
    }
}
