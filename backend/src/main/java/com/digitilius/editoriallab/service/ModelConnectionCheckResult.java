// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

public record ModelConnectionCheckResult(
        boolean success,
        long latencyMs,
        @Nullable String modelName,
        @Nullable String replyExcerpt,
        @Nullable String errorMessage,
        boolean markedInactive) {}
