// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import com.digitilius.editoriallab.publication.PublicationOutboundProperties;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeJsonHttpClientTest {

    @Test
    void blocksLoopbackWithDefaultPolicy() {
        PublicationOutboundProperties properties = new PublicationOutboundProperties();
        SafeJsonHttpClient client = new SafeJsonHttpClient(properties, new DefaultPublicAddressPolicy(), host -> {
            if ("blocked.test".equals(host)) {
                return new InetAddress[] {InetAddress.getByAddress(new byte[] {127, 0, 0, 1})};
            }
            return InetAddress.getAllByName(host);
        });
        assertThatThrownBy(() -> client.get(URI.create("http://blocked.test/wp-json"), null))
                .isInstanceOf(IOException.class);
    }
}