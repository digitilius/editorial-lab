// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

/**
 * One structured detail line for {@link DocumentValidationException}.
 *
 * @param message human-readable description
 * @param pointer JSON Pointer (RFC 6901) to the offending value, or {@code null}
 */
public record DocumentValidationDetail(String message, String pointer) {}