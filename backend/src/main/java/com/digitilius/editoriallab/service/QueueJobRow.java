// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.time.OffsetDateTime;
import org.springframework.lang.Nullable;

public record QueueJobRow(
        String taskName,
        String taskInstance,
        OffsetDateTime executionTime,
        boolean picked,
        @Nullable String pickedBy,
        @Nullable Integer consecutiveFailures,
        @Nullable OffsetDateTime lastFailure,
        @Nullable OffsetDateTime lastHeartbeat) {}
