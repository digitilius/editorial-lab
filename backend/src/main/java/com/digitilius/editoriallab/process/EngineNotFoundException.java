// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * The engine answered 404: the task or process instance does not exist (any more).
 */
public class EngineNotFoundException extends EngineException {

    public EngineNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
