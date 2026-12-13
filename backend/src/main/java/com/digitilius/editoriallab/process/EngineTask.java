// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

import java.time.Instant;

/**
 * An active user task as the engine REST API returns it (only the fields the core uses).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineTask(String id,
                         @Nullable String name,
                         String taskDefinitionKey,
                         @Nullable String assignee,
                         String processInstanceId,
                         @Nullable String processDefinitionId,
                         @Nullable String tenantId,
                         @Nullable Instant createTime) {
}
