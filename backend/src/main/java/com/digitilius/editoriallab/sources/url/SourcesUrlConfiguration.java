// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SourcesUrlProperties.class)
public class SourcesUrlConfiguration {

    @Bean
    SafeUrlFetcher safeUrlFetcher(
            SourcesUrlProperties properties,
            PublicAddressPolicy addressPolicy,
            HostResolver hostResolver) {
        return new SafeUrlFetcher(properties, addressPolicy, hostResolver);
    }

    @Bean
    HtmlMainContentExtractor htmlMainContentExtractor() {
        return new HtmlMainContentExtractor();
    }
}
