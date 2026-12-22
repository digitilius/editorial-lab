// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import java.net.InetAddress;

/** Test-only policy that allows any resolved address (loopback integration servers). */
public final class PermissivePublicAddressPolicy implements PublicAddressPolicy {

    @Override
    public boolean isAllowed(InetAddress address) {
        return true;
    }
}
