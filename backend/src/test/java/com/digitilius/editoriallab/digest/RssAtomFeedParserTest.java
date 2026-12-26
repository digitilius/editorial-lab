// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RssAtomFeedParserTest {

    private final RssAtomFeedParser parser = new RssAtomFeedParser();

    @Test
    void parsesRss20() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/rss-20.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.com/feed.xml"));
        assertThat(items).hasSize(2);
        assertThat(items.getFirst().title()).isEqualTo("First post");
        assertThat(items.getFirst().sourceUrl()).isEqualTo("https://example.com/posts/one");
        assertThat(items.getFirst().publishedAt()).isEqualTo(OffsetDateTime.parse("2024-12-07T12:00:00Z"));
        assertThat(items.getFirst().snippet()).contains("Hello").contains("world").doesNotContain("<");
        assertThat(items.get(1).sourceUrl()).isEqualTo("https://example.com/posts/guid");
    }

    @Test
    void parsesAtom10() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/atom-10.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.org/atom.xml"));
        assertThat(items).hasSize(2);
        assertThat(items.getFirst().sourceUrl()).isEqualTo("https://example.org/articles/atom-1");
        assertThat(items.getFirst().snippet()).isEqualTo("Short summary");
        assertThat(items.get(1).snippet()).contains("Body");
    }

    @Test
    void doctypeFeedStillParses() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/rss-doctype.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.com/feed.xml"));
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().title()).isEqualTo("Still parses");
    }

    @Test
    void xxeEntityDoesNotLeakFileContents() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/rss-xxe.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.com/feed.xml"));
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().title()).isEqualTo("Legitimate");
        String xml = new String(body);
        assertThat(items.toString()).doesNotContain("root:");
        if (Files.exists(java.nio.file.Path.of("/etc/passwd"))) {
            assertThat(items.toString()).doesNotContain("root:x:");
        }
    }

    @Test
    void xxeEntityInItemTitleDoesNotLeakFileContents() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/rss-xxe.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.com/feed.xml"));
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().title()).startsWith("Legitimate");
        assertNoSystemFileLeak(items);
    }

    @Test
    void externalDtdIsNotLoaded() throws Exception {
        byte[] body = Files.readAllBytes(resource("digest/feeds/rss-external-dtd.xml"));
        List<RawFeedItem> items = parser.parse(body, URI.create("https://example.com/feed.xml"));
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().sourceUrl()).isEqualTo("https://example.com/external-dtd");
        assertNoSystemFileLeak(items);
    }

    private static void assertNoSystemFileLeak(List<RawFeedItem> items) throws Exception {
        String joined = items.toString();
        assertThat(joined).doesNotContain("root:");
        java.nio.file.Path hostname = java.nio.file.Path.of("/etc/hostname");
        if (Files.exists(hostname)) {
            String host = Files.readString(hostname).strip();
            if (!host.isEmpty()) {
                assertThat(joined).doesNotContain(host);
            }
        }
    }

    @Test
    void capsItemsPerSource() {
        List<RawFeedItem> many = java.util.stream.IntStream.range(0, 60)
                .mapToObj(i -> new RawFeedItem("t" + i, "https://example.com/" + i, OffsetDateTime.now().minusDays(i), null))
                .toList();
        assertThat(RssAtomFeedParser.capNewest(many, 50)).hasSize(50);
    }

    private static java.nio.file.Path resource(String path) {
        return java.nio.file.Path.of("src/test/resources", path);
    }
}