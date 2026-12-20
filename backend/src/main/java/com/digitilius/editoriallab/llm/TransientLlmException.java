// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** Transient provider or network failure; the gateway may retry. */
public class TransientLlmException extends LlmException {

    public TransientLlmException(String code, String message) {
        super(code, message);
    }

    public TransientLlmException(String code, String message, Throwable cause) {
        super(code, message, cause);
    }
}