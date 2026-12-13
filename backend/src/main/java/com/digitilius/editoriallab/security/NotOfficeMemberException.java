// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import org.springframework.security.access.AccessDeniedException;

/**
 * Thrown when the authenticated user has no active membership in the requested editorial office.
 */
public class NotOfficeMemberException extends AccessDeniedException {

    public NotOfficeMemberException() {
        super("User is not an active member of the office");
    }

    public NotOfficeMemberException(String message) {
        super(message);
    }
}