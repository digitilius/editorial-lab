// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.net.InetAddress;
import java.net.UnknownHostException;

@TestConfiguration
public class UrlFetchTestSupport {

    public static final String TEST_HOST = "url-sources.test";

    @Bean
    @Primary
    PublicAddressPolicy permissiveUrlFetchAddressPolicy() {
        return new PermissivePublicAddressPolicy();
    }

    @Bean
    @Primary
    HostResolver loopbackTestHostResolver() {
        return host -> {
            if (!TEST_HOST.equalsIgnoreCase(host)) {
                throw new UnknownHostException(host);
            }
            return new InetAddress[] {InetAddress.getByAddress(new byte[] {127, 0, 0, 1})};
        };
    }
}
