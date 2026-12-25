// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

/**
 * A running process instance as the engine REST API returns it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineProcessInstance(String id,
                                    @Nullable String businessKey,
                                    @Nullable String tenantId,
                                    @Nullable String processDefinitionId,
                                    @Nullable String processDefinitionKey,
                                    boolean ended) {
}
