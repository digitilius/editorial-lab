// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.lang.Nullable;

import java.net.URI;

/**
 * Outcome of a safe HTTP fetch: either a body with metadata or a failure reason.
 */
public sealed interface UrlFetchResult {

    record Success(byte[] body, String contentType, URI finalUri) implements UrlFetchResult {}

    record Failure(UrlFetchFailureReason reason, @Nullable String detail) implements UrlFetchResult {}
}
