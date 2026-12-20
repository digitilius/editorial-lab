// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** Request context exceeded the model's limit. */
public class ContextTooLongException extends LlmException {

    public static final String CODE = "contextTooLong";

    public ContextTooLongException(String message) {
        super(CODE, message);
    }

    public ContextTooLongException(String message, Throwable cause) {
        super(CODE, message, cause);
    }
}