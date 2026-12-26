// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlListingFeedParserTest {

    private final HtmlListingFeedParser parser = new HtmlListingFeedParser();

    @Test
    void extractsRelativeAndAbsoluteLinksWithDates() throws Exception {
        byte[] body = Files.readAllBytes(java.nio.file.Path.of("src/test/resources/digest/feeds/listing.html"));
        List<RawFeedItem> items = parser.parse(body, "text/html; charset=utf-8", URI.create("https://example.com/news/"));
        assertThat(items).extracting(RawFeedItem::sourceUrl)
                .contains("https://example.com/news/alpha", "https://example.com/news/beta");
        RawFeedItem alpha = items.stream()
                .filter(i -> i.sourceUrl().endsWith("/alpha"))
                .findFirst()
                .orElseThrow();
        assertThat(alpha.publishedAt()).isEqualTo(OffsetDateTime.parse("2024-12-01T10:00:00Z"));
    }
}