// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

import java.util.UUID;

public record ModelConnectionAdminSaveCommand(
        @Nullable UUID officeId,
        String provider,
        String model,
        @Nullable String baseUrl,
        @Nullable String apiKey,
        boolean active,
        boolean supportsWebSearch,
        boolean llmEnabled
) {
}