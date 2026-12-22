// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultPublicAddressPolicyTest {

    private final DefaultPublicAddressPolicy policy = new DefaultPublicAddressPolicy();

    @ParameterizedTest
    @CsvSource({
            "8.8.8.8, true",
            "1.1.1.1, true",
            "10.0.0.1, false",
            "172.16.0.1, false",
            "192.168.1.1, false",
            "127.0.0.1, false",
            "169.254.169.254, false",
            "100.64.0.1, false",
            "0.1.2.3, false",
            "192.0.0.1, false",
            "198.18.0.1, false",
            "240.0.0.1, false",
            "255.255.255.255, false",
            "192.88.99.1, false",
            "192.0.2.1, false",
            "198.51.100.1, false",
            "203.0.113.1, false",
            "224.0.0.1, false",
    })
    void ipv4Policy(String host, boolean allowed) throws Exception {
        assertThat(policy.isAllowed(InetAddress.getByName(host))).isEqualTo(allowed);
    }

    @ParameterizedTest
    @CsvSource({
            "::1, false",
            "::, false",
            "2001:db8::1, false",
            "fe80::1, false",
            "fc00::1, false",
            "ff02::1, false",
            "64:ff9b::192.0.2.1, false",
            "2002:c000:0201::, false",
            "2001::1, false",
            "100::1, false",
            "fec0::1, false",
    })
    void ipv6Policy(String host, boolean allowed) throws Exception {
        assertThat(policy.isAllowed(InetAddress.getByName(host))).isEqualTo(allowed);
    }

    @Test
    void ipv4MappedPrivateIsBlocked() throws Exception {
        InetAddress mapped = InetAddress.getByName("::ffff:127.0.0.1");
        assertThat(policy.isAllowed(mapped)).isFalse();
    }
}
