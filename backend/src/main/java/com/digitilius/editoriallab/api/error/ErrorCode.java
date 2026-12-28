// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

/**
 * Stable machine-readable error codes from the OpenAPI contract ({@code ErrorCode} schema).
 */
public enum ErrorCode {

    VALIDATION,
    UNAUTHENTICATED,
    NO_MEMBERSHIP,
    ROLE_REQUIRED,
    NOT_FOUND,
    DRAFT_DIRTY,
    NOT_ASSIGNEE,
    STALE_REVISION,
    TRANSITION_BLOCKED,
    UNKNOWN_NODE,
    SCHEMA_VERSION,
    CONFLICT,
    NOT_IMPLEMENTED,
    ENGINE_UNAVAILABLE,
    QUOTA_EXCEEDED,
    RATE_LIMITED,
    INVITE_NOT_AVAILABLE
}
