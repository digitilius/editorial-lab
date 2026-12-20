// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** BYOK credentials were rejected by the provider. */
public class ByokKeyFailedException extends LlmException {

    public static final String CODE = "byokKeyFailed";

    public ByokKeyFailedException(String message) {
        super(CODE, message);
    }

    public ByokKeyFailedException(String message, Throwable cause) {
        super(CODE, message, cause);
    }
}