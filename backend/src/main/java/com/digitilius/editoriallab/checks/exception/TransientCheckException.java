// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.exception;

/** Temporary failure (network, rate limit, model timeout) eligible for retries. */
public class TransientCheckException extends CheckBlockException {

    public TransientCheckException(String message) {
        super(message);
    }

    public TransientCheckException(String message, Throwable cause) {
        super(message, cause);
    }
}