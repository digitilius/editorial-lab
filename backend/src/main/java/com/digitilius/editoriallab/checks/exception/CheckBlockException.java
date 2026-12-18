// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.exception;

/** Base checked exception for check block failures. */
public class CheckBlockException extends Exception {

    public CheckBlockException(String message) {
        super(message);
    }

    public CheckBlockException(String message, Throwable cause) {
        super(message, cause);
    }
}