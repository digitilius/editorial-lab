// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.OfficeFeedSourceKind;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Component("editlab_FeedParseService")
public class FeedParseService {

    private final RssAtomFeedParser rssAtomFeedParser = new RssAtomFeedParser();
    private final HtmlListingFeedParser htmlListingFeedParser = new HtmlListingFeedParser();

    public List<RawFeedItem> parse(
            OfficeFeedSourceKind kind, byte[] body, @Nullable String contentType, URI baseUri) throws Exception {
        if (looksLikeXml(body)) {
            return rssAtomFeedParser.parse(body, baseUri);
        }
        if (kind == OfficeFeedSourceKind.HTML || looksLikeHtml(body)) {
            // HTML listing, or an RSS/ATOM source whose URL serves an HTML page instead of a feed.
            return htmlListingFeedParser.parse(body, contentType, baseUri);
        }
        return rssAtomFeedParser.parse(body, baseUri);
    }

    static boolean looksLikeHtml(byte[] body) {
        String head = new String(body, 0, Math.min(body.length, 512), StandardCharsets.UTF_8)
                .stripLeading()
                .toLowerCase(java.util.Locale.ROOT);
        return head.startsWith("<!doctype html") || head.startsWith("<html") || head.contains("<html");
    }

    static boolean looksLikeXml(byte[] body) {
        String head = new String(body, 0, Math.min(body.length, 256), StandardCharsets.UTF_8).stripLeading();
        return head.startsWith("<?xml") || head.startsWith("<rss") || head.startsWith("<feed") || head.startsWith("<RDF");
    }
}