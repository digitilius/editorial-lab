// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Thrown when a finding cannot accept a decision in its current state.
 */
public class FindingConflictException extends RuntimeException {

    public FindingConflictException(String message) {
        super(message);
    }
}