// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Optimistic locking conflict while saving a working draft (mapped to HTTP 409 in sub-issue 1.3.7).
 */
public class DraftConflictException extends RuntimeException {

    public enum Reason {
        NOT_ASSIGNEE,
        STALE_REVISION,
        DRAFT_DIRTY
    }

    private final Reason reason;

    public DraftConflictException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}