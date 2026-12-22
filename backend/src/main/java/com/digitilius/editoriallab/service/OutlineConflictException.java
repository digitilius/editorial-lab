// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Optimistic locking conflict while saving an article outline.
 */
public class OutlineConflictException extends RuntimeException {

    public enum Reason {
        STALE_REVISION
    }

    private final Reason reason;

    public OutlineConflictException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}