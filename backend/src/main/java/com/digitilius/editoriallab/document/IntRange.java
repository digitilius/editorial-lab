// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

/**
 * Half-open range {@code [start, end)} in UTF-16 code units (Java {@link String} indices).
 */
public record IntRange(int start, int end) {}