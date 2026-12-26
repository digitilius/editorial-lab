// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.OfficeFeedSourceKind;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.assertj.core.api.Assertions.assertThat;

class FeedParseServiceTest {

    private final FeedParseService service = new FeedParseService();

    @Test
    void sniffsXmlDespiteHtmlKind() throws Exception {
        byte[] body = Files.readAllBytes(java.nio.file.Path.of("src/test/resources/digest/feeds/rss-20.xml"));
        var items = service.parse(OfficeFeedSourceKind.HTML, body, "text/html", URI.create("https://example.com/"));
        assertThat(items).isNotEmpty();
    }

    @Test
    void routesHtmlListing() throws Exception {
        byte[] body = Files.readAllBytes(java.nio.file.Path.of("src/test/resources/digest/feeds/listing.html"));
        var items = service.parse(OfficeFeedSourceKind.HTML, body, "text/html", URI.create("https://example.com/"));
        assertThat(items).isNotEmpty();
    }

    @Test
    void rssKindServingHtmlFallsBackToListing() throws Exception {
        byte[] body = Files.readAllBytes(java.nio.file.Path.of("src/test/resources/digest/feeds/listing.html"));
        var items = service.parse(OfficeFeedSourceKind.RSS, body, "text/html", URI.create("https://example.com/news/"));
        assertThat(items).extracting(RawFeedItem::sourceUrl)
                .contains("https://example.com/news/alpha", "https://example.com/news/beta");
    }

    @Test
    void looksLikeXmlDetectsFeedPrefix() {
        assertThat(FeedParseService.looksLikeXml("<?xml version=\"1.0\"?><rss".getBytes(StandardCharsets.UTF_8))).isTrue();
        assertThat(FeedParseService.looksLikeXml("<html>".getBytes(StandardCharsets.UTF_8))).isFalse();
    }
}