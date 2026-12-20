// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

import java.net.URI;

public record ModelConnectionPutCommand(
        String provider,
        String model,
        @Nullable URI baseUrl,
        @Nullable String apiKey,
        @Nullable Boolean active
) {
}