// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.springframework.lang.Nullable;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Parses publication timestamps from RSS and Atom feeds. */
final class DigestFeedDates {

    private static final ZoneId RSS_DEFAULT_ZONE = ZoneId.of("GMT");

    private DigestFeedDates() {}

    @Nullable
    static OffsetDateTime parseRssPubDate(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            ZonedDateTime zdt = ZonedDateTime.parse(text.strip(), DateTimeFormatter.RFC_1123_DATE_TIME);
            return zdt.toOffsetDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                Instant instant = DateTimeFormatter.RFC_1123_DATE_TIME
                        .withLocale(Locale.US)
                        .parse(text.strip(), Instant::from);
                return instant.atZone(RSS_DEFAULT_ZONE).toOffsetDateTime();
            } catch (DateTimeParseException second) {
                return null;
            }
        }
    }

    @Nullable
    static OffsetDateTime parseAtomDate(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.strip();
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return ZonedDateTime.parse(value).toOffsetDateTime();
            } catch (DateTimeParseException second) {
                return null;
            }
        }
    }
}