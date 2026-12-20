// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

/** Masks API keys for read-only surfaces; never logs or persists masked values as secrets. */
public final class ApiKeyMasker {

    private static final String SHORT_MASK = "••••••••";
    private static final String LONG_PREFIX = "••••";

    private ApiKeyMasker() {
    }

    public static String mask(@Nullable String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return SHORT_MASK;
        }
        if (apiKey.length() < 8) {
            return SHORT_MASK;
        }
        return LONG_PREFIX + apiKey.substring(apiKey.length() - 4);
    }
}