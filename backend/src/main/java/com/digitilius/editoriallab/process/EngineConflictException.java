// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * The engine answered 409, for example a claim of a task that someone else has already claimed.
 */
public class EngineConflictException extends EngineException {

    public EngineConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
