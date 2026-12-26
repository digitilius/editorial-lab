// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;

/** One entry parsed from a feed before period filtering and deduplication. */
public record RawFeedItem(
        @Nullable String title, String sourceUrl, @Nullable OffsetDateTime publishedAt, @Nullable String snippet) {}