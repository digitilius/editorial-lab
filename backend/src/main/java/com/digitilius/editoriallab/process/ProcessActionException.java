// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * A panel action cannot be performed now.
 */
public class ProcessActionException extends RuntimeException {

    /** Why the action was refused. */
    public enum Reason {
        /** The action does not fit the current task (or there is no open task). */
        NOT_AVAILABLE,
        /** The task belongs to another member. */
        NOT_ASSIGNEE,
        /** Another editor has already taken the task from the pool. */
        TAKEN,
        /** The engine cannot be reached; the action may be retried. */
        ENGINE_UNAVAILABLE
    }

    private final Reason reason;

    public ProcessActionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
