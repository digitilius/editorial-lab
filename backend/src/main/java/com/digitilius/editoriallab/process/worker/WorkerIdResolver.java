// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.UUID;

/** Resolves a stable worker id for external-job acquire/complete/fail calls. */
final class WorkerIdResolver {

    private WorkerIdResolver() {
    }

    static String resolve(String configuredWorkerId) {
        if (configuredWorkerId != null && !configuredWorkerId.isBlank()) {
            return configuredWorkerId.trim();
        }
        String hostPrefix;
        try {
            hostPrefix = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            hostPrefix = "unknown";
        }
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return hostPrefix + "-" + suffix;
    }
}