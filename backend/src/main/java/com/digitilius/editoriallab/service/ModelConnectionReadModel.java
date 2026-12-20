// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

import java.util.UUID;

/** Internal read model aligned with the REST {@code ModelConnection} schema; no secret fields. */
public record ModelConnectionReadModel(
        UUID id,
        String provider,
        String model,
        @Nullable String baseUrl,
        boolean supportsWebSearch,
        boolean active,
        String apiKeyMasked,
        boolean dataLeavesRussia
) {
}