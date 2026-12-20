// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Prompt version workflow or validation failure (admin UI and tests; not an OpenAPI error code).
 */
public class PromptVersionException extends RuntimeException {

    public enum Code {
        ILLEGAL_TRANSITION,
        BLANK_TEXT,
        INVALID_PARAMS,
        MISSING_REVIEW_COMMENT
    }

    private final Code code;

    public PromptVersionException(Code code) {
        super(code.name());
        this.code = code;
    }

    public PromptVersionException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}