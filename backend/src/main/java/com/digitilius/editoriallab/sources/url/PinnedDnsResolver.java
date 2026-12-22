// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.apache.hc.client5.http.DnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Resolves hosts through {@link HostResolver} and returns only addresses allowed by {@link PublicAddressPolicy}.
 */
final class PinnedDnsResolver implements DnsResolver {

    private final HostResolver hostResolver;
    private final PublicAddressPolicy addressPolicy;

    PinnedDnsResolver(HostResolver hostResolver, PublicAddressPolicy addressPolicy) {
        this.hostResolver = hostResolver;
        this.addressPolicy = addressPolicy;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        if (UrlSourceValidator.isBlockedHostname(host)) {
            throw new UnknownHostException("blocked hostname: " + host);
        }
        InetAddress[] addresses = hostResolver.resolveAll(host);
        if (addresses.length == 0) {
            throw new UnknownHostException("no addresses for " + host);
        }
        for (InetAddress address : addresses) {
            if (!addressPolicy.isAllowed(address)) {
                throw new UnknownHostException("blocked address for " + host);
            }
        }
        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        resolve(host);
        // No reverse lookup: the canonical name is not used for routing.
        return host;
    }
}
