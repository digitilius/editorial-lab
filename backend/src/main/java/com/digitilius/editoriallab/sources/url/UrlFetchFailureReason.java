// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

/**
 * Stable codes for URL fetch failures (logged, not exposed on the API).
 */
public enum UrlFetchFailureReason {
    BLOCKED_ADDRESS,
    DNS_FAILED,
    INVALID_REDIRECT,
    TOO_MANY_REDIRECTS,
    TIMEOUT,
    RESPONSE_TOO_LARGE,
    UNSUPPORTED_CONTENT_TYPE,
    MISSING_CONTENT_TYPE,
    HTTP_ERROR,
    EMPTY_BODY,
    EMPTY_EXTRACTED_TEXT,
    DECODE_ERROR,
    UNSUPPORTED_CONTENT_ENCODING,
    IO_ERROR,
    DISABLED
}
