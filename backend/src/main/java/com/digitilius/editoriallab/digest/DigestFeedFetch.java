// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.sources.url.SafeUrlFetcher;
import com.digitilius.editoriallab.sources.url.UrlFetchResult;
import com.digitilius.editoriallab.sources.url.UrlSourceValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component("editlab_DigestFeedFetch")
public class DigestFeedFetch {

    private static final Logger log = LoggerFactory.getLogger(DigestFeedFetch.class);

    private final SafeUrlFetcher safeUrlFetcher;

    public DigestFeedFetch(SafeUrlFetcher safeUrlFetcher) {
        this.safeUrlFetcher = safeUrlFetcher;
    }

    public Optional<FetchedFeed> fetch(OfficeFeedSource source) {
        String validated;
        try {
            validated = UrlSourceValidator.validateAndNormalize(source.getUrl());
        } catch (ApiException exception) {
            log.warn(
                    "Feed source {} skipped: invalid url {}",
                    source.getId(),
                    exception.getMessage());
            return Optional.empty();
        }
        UrlFetchResult result = safeUrlFetcher.fetch(validated);
        if (result instanceof UrlFetchResult.Failure failure) {
            log.warn(
                    "Feed source {} fetch failed: {} {}",
                    source.getId(),
                    failure.reason(),
                    failure.detail());
            return Optional.empty();
        }
        UrlFetchResult.Success success = (UrlFetchResult.Success) result;
        return Optional.of(new FetchedFeed(success.body(), success.contentType(), success.finalUri()));
    }

    public record FetchedFeed(byte[] body, String contentType, java.net.URI finalUri) {}
}