// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.entity.CheckType;
import java.time.Duration;
import java.util.Set;

/** Static description of a check block. */
public record BlockDescriptor(
        String id,
        CheckType checkType,
        BlockEngine engine,
        BlockScope scope,
        int version,
        Set<String> promptCodes,
        Duration timeout,
        boolean autoFixCapable) {

    public BlockDescriptor {
        promptCodes = promptCodes == null ? Set.of() : Set.copyOf(promptCodes);
    }
}