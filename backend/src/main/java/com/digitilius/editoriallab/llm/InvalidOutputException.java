// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** Model output did not match the required JSON schema after repair. */
public class InvalidOutputException extends LlmException {

    public static final String CODE = "invalidOutput";

    public InvalidOutputException(String message) {
        super(CODE, message);
    }

    public InvalidOutputException(String message, Throwable cause) {
        super(CODE, message, cause);
    }
}