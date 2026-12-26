// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.lang.Nullable;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Heuristic extraction of article links from HTML listing pages. */
public class HtmlListingFeedParser {

    private static final Pattern NAV_LIKE = Pattern.compile("(nav|menu|footer|login|sign-?in|signup|register|privacy)", Pattern.CASE_INSENSITIVE);

    public List<RawFeedItem> parse(byte[] body, @Nullable String contentType, URI baseUri) {
        String charsetName = charsetName(contentType);
        Document document;
        try {
            document = Jsoup.parse(new ByteArrayInputStream(body), charsetName, baseUri.toString());
        } catch (java.io.IOException exception) {
            return List.of();
        }
        List<Element> anchors = new ArrayList<>();
        anchors.addAll(document.select("article a[href]"));
        anchors.addAll(document.select("main a[href]"));
        anchors.addAll(document.select("h2 a[href], h3 a[href]"));
        Set<String> seen = new LinkedHashSet<>();
        List<RawFeedItem> items = new ArrayList<>();
        for (Element anchor : anchors) {
            if (items.size() >= RssAtomFeedParser.MAX_ITEMS_PER_SOURCE) {
                break;
            }
            String href = anchor.attr("href");
            if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:")) {
                continue;
            }
            String resolved = resolveItemUrl(href, baseUri);
            if (resolved == null || !seen.add(resolved)) {
                continue;
            }
            if (looksLikeNav(anchor)) {
                continue;
            }
            String title = anchor.text().strip();
            OffsetDateTime published = publishedNear(anchor);
            items.add(new RawFeedItem(title.isEmpty() ? null : title, resolved, published, null));
        }
        return items;
    }

    @Nullable
    private static OffsetDateTime publishedNear(Element anchor) {
        Element row = anchor.parent();
        for (int depth = 0; depth < 4 && row != null; depth++, row = row.parent()) {
            Element time = row.selectFirst("time[datetime]");
            if (time != null) {
                OffsetDateTime parsed = DigestFeedDates.parseAtomDate(time.attr("datetime"));
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        return null;
    }

    private static boolean looksLikeNav(Element anchor) {
        String classes = anchor.className() + " " + ancestorClassNames(anchor);
        return NAV_LIKE.matcher(classes).find();
    }

    private static String ancestorClassNames(Element anchor) {
        StringBuilder builder = new StringBuilder();
        Element parent = anchor.parent();
        for (int depth = 0; depth < 3 && parent != null; depth++, parent = parent.parent()) {
            builder.append(' ').append(parent.className());
        }
        return builder.toString();
    }

    @Nullable
    private static String resolveItemUrl(String href, URI baseUri) {
        try {
            URI resolved = baseUri.resolve(href.strip());
            if (!"http".equalsIgnoreCase(resolved.getScheme()) && !"https".equalsIgnoreCase(resolved.getScheme())) {
                return null;
            }
            return resolved.toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    @Nullable
    private static String charsetName(@Nullable String contentType) {
        if (contentType == null) {
            return null;
        }
        int idx = contentType.toLowerCase(Locale.ROOT).indexOf("charset=");
        if (idx < 0) {
            return null;
        }
        String value = contentType.substring(idx + "charset=".length()).strip();
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() > 1) {
            value = value.substring(1, value.length() - 1);
        }
        int semi = value.indexOf(';');
        if (semi >= 0) {
            value = value.substring(0, semi);
        }
        return value.isBlank() ? null : value.strip();
    }
}