// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import java.net.InetAddress;
import java.util.Collection;

/**
 * Decides whether a resolved IP address may be contacted for URL source fetches.
 */
public interface PublicAddressPolicy {

    boolean isAllowed(InetAddress address);

    default boolean allowsAllResolved(Collection<InetAddress> addresses) {
        for (InetAddress address : addresses) {
            if (!isAllowed(address)) {
                return false;
            }
        }
        return true;
    }
}
