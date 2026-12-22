// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * Production SSRF policy: rejects private, special-use, multicast and documentation IPv4/IPv6 ranges.
 */
@Component
public class DefaultPublicAddressPolicy implements PublicAddressPolicy {

    @Override
    public boolean isAllowed(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }

        if (address instanceof Inet4Address ipv4) {
            return isAllowedIpv4(ipv4.getAddress());
        }
        if (address instanceof Inet6Address ipv6) {
            return isAllowedIpv6(ipv6);
        }
        return false;
    }

    private static boolean isAllowedIpv4(byte[] octets) {
        int o0 = octets[0] & 0xFF;
        int o1 = octets[1] & 0xFF;
        int o2 = octets[2] & 0xFF;
        int o3 = octets[3] & 0xFF;
        int packed = (o0 << 24) | (o1 << 16) | (o2 << 8) | o3;

        if (inCidr(packed, 32, 0x0A000000, 8)) { // 10.0.0.0/8
            return false;
        }
        if (inCidr(packed, 32, 0xAC100000, 12)) { // 172.16.0.0/12
            return false;
        }
        if (inCidr(packed, 32, 0x7F000000, 8)) { // 127.0.0.0/8
            return false;
        }
        if (inCidr(packed, 32, 0xA9FE0000, 16)) { // 169.254.0.0/16
            return false;
        }
        if (inCidr(packed, 32, 0x64400000, 10)) { // 100.64.0.0/10
            return false;
        }
        if (inCidr(packed, 32, 0x00000000, 8)) { // 0.0.0.0/8
            return false;
        }
        if (inCidr(packed, 32, 0xC0000000, 24)) { // 192.0.0.0/24
            return false;
        }
        if (inCidr(packed, 32, 0xC6120000, 15)) { // 198.18.0.0/15
            return false;
        }
        if (inCidr(packed, 32, 0xF0000000, 4)) { // 240.0.0.0/4
            return false;
        }
        if (packed == 0xFFFFFFFF) {
            return false;
        }
        if (inCidr(packed, 32, 0xC0586300, 24)) { // 192.88.99.0/24
            return false;
        }
        if (inCidr(packed, 32, 0xC0000200, 24)) { // 192.0.2.0/24
            return false;
        }
        if (inCidr(packed, 32, 0xC6336400, 24)) { // 198.51.100.0/24
            return false;
        }
        if (inCidr(packed, 32, 0xCB007100, 24)) { // 203.0.113.0/24
            return false;
        }
        if (inCidr(packed, 32, 0xE0000000, 4)) { // 224.0.0.0/4
            return false;
        }
        return true;
    }

    boolean isAllowedIpv6(Inet6Address address) {
        byte[] bytes = address.getAddress();
        if (isAllZero(bytes)) {
            return false;
        }
        if (isIpv6Loopback(bytes)) {
            return false;
        }
        Inet4Address embedded = extractEmbeddedIpv4(bytes);
        if (embedded != null && !isAllowed(embedded)) {
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x00, 0x64, (byte) 0xFF, (byte) 0x9B}, 96)) { // NAT64 64:ff9b::/96
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x00, 0x64, (byte) 0xFF, (byte) 0x9B, 0x00, 0x01}, 48)) { // 64:ff9b:1::/48
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x20, 0x02}, 16)) { // 6to4
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x20, 0x01, 0x00, 0x00}, 32)) { // Teredo 2001::/32
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x20, 0x01, 0x0D, (byte) 0xB8}, 32)) { // 2001:db8::/32
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00}, 64)) { // 100::/64
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {(byte) 0xFE, (byte) 0x80}, 10)) { // fe80::/10
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {(byte) 0xFE, (byte) 0xC0}, 10)) { // fec0::/10
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {(byte) 0xFF}, 8)) { // ff00::/8
            return false;
        }
        if (matchesPrefix(bytes, new byte[] {(byte) 0xFC}, 7) || matchesPrefix(bytes, new byte[] {(byte) 0xFD}, 7)) {
            return false; // fc00::/7 ULA
        }
        return true;
    }

    private static Inet4Address extractEmbeddedIpv4(byte[] ipv6) {
        if (isIpv4Mapped(ipv6)) {
            byte[] v4 = new byte[] {ipv6[12], ipv6[13], ipv6[14], ipv6[15]};
            try {
                return (Inet4Address) InetAddress.getByAddress(v4);
            } catch (Exception ignored) {
                return null;
            }
        }
        if (isIpv4Compatible(ipv6)) {
            byte[] v4 = new byte[] {ipv6[12], ipv6[13], ipv6[14], ipv6[15]};
            try {
                return (Inet4Address) InetAddress.getByAddress(v4);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean isIpv4Mapped(byte[] bytes) {
        for (int index = 0; index < 10; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF;
    }

    private static boolean isIpv4Compatible(byte[] bytes) {
        for (int index = 0; index < 12; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllZero(byte[] bytes) {
        for (byte value : bytes) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIpv6Loopback(byte[] bytes) {
        if (bytes[15] != 1) {
            return false;
        }
        for (int index = 0; index < 15; index++) {
            if (bytes[index] != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean inCidr(int address, int width, int network, int prefixLength) {
        int mask = prefixLength == 0 ? 0 : -1 << (width - prefixLength);
        return (address & mask) == (network & mask);
    }

    private static boolean matchesPrefix(byte[] address, byte[] prefix, int prefixBits) {
        int fullBytes = prefixBits / 8;
        int remainingBits = prefixBits % 8;
        // Prefix arrays may omit trailing zero bytes.
        for (int index = 0; index < fullBytes; index++) {
            byte expected = index < prefix.length ? prefix[index] : 0;
            if (address[index] != expected) {
                return false;
            }
        }
        if (remainingBits == 0) {
            return true;
        }
        byte expected = fullBytes < prefix.length ? prefix[fullBytes] : 0;
        int mask = (byte) (-1 << (8 - remainingBits));
        return (address[fullBytes] & mask) == (expected & mask);
    }
}
