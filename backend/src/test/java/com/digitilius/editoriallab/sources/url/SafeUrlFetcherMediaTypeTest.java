// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SafeUrlFetcherMediaTypeTest {

    @Test
    void allowsSyndicationXmlAndRejectsPdf() {
        assertThat(SafeUrlFetcher.isAllowedMediaType("application/rss+xml")).isTrue();
        assertThat(SafeUrlFetcher.isAllowedMediaType("application/atom+xml")).isTrue();
        assertThat(SafeUrlFetcher.isAllowedMediaType("application/feed+xml")).isTrue();
        assertThat(SafeUrlFetcher.isAllowedMediaType("application/xml")).isTrue();
        assertThat(SafeUrlFetcher.isAllowedMediaType("application/pdf")).isFalse();
    }
}