// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.sources.url.HostResolver;
import com.digitilius.editoriallab.sources.url.PublicAddressPolicy;
import com.digitilius.editoriallab.sources.url.SafeJsonHttpClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PublicationOutboundProperties.class)
public class PublicationConfiguration {

    @Bean
    SafeJsonHttpClient publicationSafeJsonHttpClient(
            PublicationOutboundProperties properties,
            PublicAddressPolicy addressPolicy,
            HostResolver hostResolver) {
        return new SafeJsonHttpClient(properties, addressPolicy, hostResolver);
    }
}