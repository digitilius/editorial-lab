// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.exception;

/** Signals db-scheduler that the check block job should be rescheduled. */
public class RetryableCheckBlockException extends RuntimeException {

    public enum RetryKind {
        TRANSIENT,
        INVALID_OUTPUT
    }

    private final RetryKind kind;

    public RetryableCheckBlockException(Throwable cause, RetryKind kind) {
        super(cause);
        this.kind = kind;
    }

    public RetryKind kind() {
        return kind;
    }
}