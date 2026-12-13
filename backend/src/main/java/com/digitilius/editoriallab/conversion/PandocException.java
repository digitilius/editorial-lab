// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

/**
 * A Pandoc run failed. The message never contains document text.
 */
public class PandocException extends RuntimeException {

    /** Why the run failed. */
    public enum Reason {
        /** The executable could not be started. */
        NOT_AVAILABLE,
        /** The input exceeds {@code editorial.pandoc.max-input-size}. */
        INPUT_TOO_LARGE,
        /** The output exceeds {@code editorial.pandoc.max-output-size}. */
        OUTPUT_TOO_LARGE,
        /** The run exceeded {@code editorial.pandoc.timeout}. */
        TIMEOUT,
        /** The input was rejected before Pandoc ran (for example an unsafe image path). */
        INVALID_INPUT,
        /** Pandoc exited with a non-zero code. */
        FAILED
    }

    private final Reason reason;

    public PandocException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public PandocException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
