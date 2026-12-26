// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class DigestUrlNormalizerTest {

    @Test
    void normalizesTrackingParamsFragmentsAndTrailingSlash() {
        URI base = URI.create("https://Example.com:443/base/");
        String normalized = DigestUrlNormalizer.normalizeForDedup(
                "HTTPS://EXAMPLE.COM/path/?utm_source=x&keep=1&fbclid=abc#section", base);
        assertThat(normalized).isEqualTo("https://example.com/path?keep=1");
    }

    @Test
    void keepsPercentEncodingInQueryAndPath() {
        URI base = URI.create("https://example.com/");
        String normalized = DigestUrlNormalizer.normalizeForDedup(
                "https://example.com/a%20b/c?q=x%26y&utm_medium=rss&p=1+2", base);
        assertThat(normalized).isEqualTo("https://example.com/a%20b/c?q=x%26y&p=1+2");
    }

    @Test
    void resolvesRelativeAgainstFetchBase() {
        String normalized =
                DigestUrlNormalizer.normalizeForDedup("/article/1/", URI.create("https://example.org/feed/"));
        assertThat(normalized).isEqualTo("https://example.org/article/1");
    }
}