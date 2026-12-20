// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

import java.time.Instant;

/** A row from {@code /history/historic-activity-instances} for a finished activity. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineHistoricActivity(
        String activityId,
        String activityType,
        @Nullable Instant endTime) {
}