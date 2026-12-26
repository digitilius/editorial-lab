// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.OfficeFeedSource;
import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Feed item ready for enrichment and persistence. */
public record CollectedFeedItem(
        UUID feedSourceId,
        @Nullable String sourceTitle,
        @Nullable String title,
        String normalizedUrl,
        @Nullable OffsetDateTime publishedAt,
        @Nullable String snippet) {

    public static CollectedFeedItem from(
            OfficeFeedSource source, RawFeedItem raw, String normalizedUrl) {
        return new CollectedFeedItem(
                source.getId(),
                source.getTitle(),
                raw.title(),
                normalizedUrl,
                raw.publishedAt(),
                raw.snippet());
    }
}