// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * Fetches a URL and extracts plain text plus optional HTML page title.
 */
@Component
public class UrlSourceTextExtractor {

    public record Outcome(
            String text,
            @Nullable String pageTitle,
            @Nullable UrlFetchFailureReason failureReason) {}

    private final SafeUrlFetcher safeUrlFetcher;
    private final HtmlMainContentExtractor htmlMainContentExtractor;

    public UrlSourceTextExtractor(SafeUrlFetcher safeUrlFetcher, HtmlMainContentExtractor htmlMainContentExtractor) {
        this.safeUrlFetcher = safeUrlFetcher;
        this.htmlMainContentExtractor = htmlMainContentExtractor;
    }

    public Outcome extract(String validatedUrl) {
        UrlFetchResult result = safeUrlFetcher.fetch(validatedUrl);
        if (result instanceof UrlFetchResult.Failure failure) {
            return new Outcome("", null, failure.reason());
        }
        UrlFetchResult.Success success = (UrlFetchResult.Success) result;
        String mediaType = SafeUrlFetcher.parseMediaType(success.contentType());
        try {
            if (mediaType.equals("text/plain")) {
                String text = UrlPlainTextDecoder.decode(success.body(), success.contentType());
                if (text.isBlank()) {
                    return new Outcome("", null, UrlFetchFailureReason.EMPTY_EXTRACTED_TEXT);
                }
                return new Outcome(text, null, null);
            }
            HtmlMainContentExtractor.Extracted extracted =
                    htmlMainContentExtractor.extract(success.body(), success.contentType(), success.finalUri().toString());
            if (extracted.text().isBlank()) {
                return new Outcome("", extracted.pageTitle(), UrlFetchFailureReason.EMPTY_EXTRACTED_TEXT);
            }
            return new Outcome(extracted.text(), extracted.pageTitle(), null);
        } catch (RuntimeException exception) {
            return new Outcome("", null, UrlFetchFailureReason.DECODE_ERROR);
        }
    }
}
