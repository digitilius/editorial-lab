// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/** Thrown when an editor override is attempted without a non-blank reason (mapped to 400 in the API layer). */
public class OverrideReasonRequiredException extends RuntimeException {

    public OverrideReasonRequiredException(String message) {
        super(message);
    }
}