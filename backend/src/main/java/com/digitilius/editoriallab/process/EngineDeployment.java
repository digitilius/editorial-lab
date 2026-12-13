// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

/**
 * A deployment of process definitions in the engine.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineDeployment(String id, @Nullable String name, @Nullable String tenantId) {
}
