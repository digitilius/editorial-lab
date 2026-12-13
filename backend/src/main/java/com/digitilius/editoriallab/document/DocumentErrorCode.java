// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

/**
 * Validation failure category for ProseMirror document processing (REST mapping comes in a later step).
 */
public enum DocumentErrorCode {

    VALIDATION,
    UNKNOWN_NODE,
    SCHEMA_VERSION
}