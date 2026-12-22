// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.util.unit.DataSize;

import java.time.Duration;

final class SafeUrlFetcherTestSupport {

    private SafeUrlFetcherTestSupport() {
    }

    static SafeUrlFetcher fetcher(PublicAddressPolicy policy, HostResolver hostResolver) {
        return fetcher(policy, hostResolver, Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    static SafeUrlFetcher fetcher(
            PublicAddressPolicy policy,
            HostResolver hostResolver,
            Duration connect,
            Duration read,
            Duration total) {
        SourcesUrlProperties properties = new SourcesUrlProperties();
        properties.setConnectTimeout(connect);
        properties.setReadTimeout(read);
        properties.setTotalTimeout(total);
        properties.setMaxBytes(DataSize.ofMegabytes(2));
        properties.setMaxRedirects(5);
        properties.setUserAgent("EditorialLab-Test/1.0");
        return new SafeUrlFetcher(properties, policy, hostResolver);
    }
}
