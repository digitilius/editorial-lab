// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.jsoup.Jsoup;
import org.springframework.lang.Nullable;

/** Plain-text snippets from feed fields and LLM fallbacks. */
final class DigestSnippetSupport {

    static final int SNIPPET_STORE_MAX = 4000;
    static final int FALLBACK_SUMMARY_MAX = 600;

    private DigestSnippetSupport() {}

    @Nullable
    static String htmlToPlain(@Nullable String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        String text = Jsoup.parse(html).text().strip();
        return text.isEmpty() ? null : truncate(text, SNIPPET_STORE_MAX);
    }

    static String fallbackSummary(@Nullable String snippet, @Nullable String title) {
        String base = snippet;
        if (base == null || base.isBlank()) {
            base = title == null ? "" : title;
        }
        return truncate(base.strip(), FALLBACK_SUMMARY_MAX);
    }

    static String truncate(String value, int max) {
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}