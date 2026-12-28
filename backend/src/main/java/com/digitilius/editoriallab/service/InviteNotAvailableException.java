// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Thrown when an invite exists but cannot be redeemed (inactive, expired, or exhausted).
 */
public class InviteNotAvailableException extends RuntimeException {

    public InviteNotAvailableException(String message) {
        super(message);
    }
}