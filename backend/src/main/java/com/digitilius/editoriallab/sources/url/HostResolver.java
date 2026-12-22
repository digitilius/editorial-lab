// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Resolves host names for URL fetches (injectable in tests).
 */
public interface HostResolver {

    InetAddress[] resolveAll(String host) throws UnknownHostException;
}
