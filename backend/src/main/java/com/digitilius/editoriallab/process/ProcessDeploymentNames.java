// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * Engine deployment and resource names per process key (Track 9.1).
 */
public final class ProcessDeploymentNames {

    private ProcessDeploymentNames() {
    }

    public static String deploymentNameForSha256(String processKey, String sha256Hex) {
        if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
            return ArticleCycleProcess.deploymentNameForSha256(sha256Hex);
        }
        if (sha256Hex == null || sha256Hex.length() < 12) {
            throw new IllegalArgumentException("sha256 hex must be at least 12 characters");
        }
        return processKey + "-" + sha256Hex.substring(0, 12);
    }

    public static String resourceFileName(String processKey) {
        if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
            return ArticleCycleProcess.RESOURCE_NAME;
        }
        return processKey + ".bpmn";
    }
}