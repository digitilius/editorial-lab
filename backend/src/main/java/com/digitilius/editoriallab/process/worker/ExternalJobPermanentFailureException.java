// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

/** Signals that the engine should not retry this external job ({@code fail} with {@code retries=0}). */
public final class ExternalJobPermanentFailureException extends Exception {

    public ExternalJobPermanentFailureException(String message) {
        super(message);
    }

    public ExternalJobPermanentFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}