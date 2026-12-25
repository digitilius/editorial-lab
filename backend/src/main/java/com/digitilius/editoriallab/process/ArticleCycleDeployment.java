// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.springframework.lang.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Shared article-cycle BPMN deployment helpers for the admin deploy path and {@link ProcessDeployer}.
 */
public final class ArticleCycleDeployment {

    public enum Outcome {
        DEPLOYED,
        ALREADY_PRESENT
    }

    public record Result(Outcome outcome, @Nullable EngineDeployment deployment) {
    }

    private ArticleCycleDeployment() {
    }

    public static byte[] bpmnUtf8Bytes(String bpmnXml) {
        return bpmnXml.getBytes(StandardCharsets.UTF_8);
    }

    public static Result deployIfAbsent(EngineClient engineClient,
                                        UUID officeId,
                                        String deploymentName,
                                        byte[] bpmn) {
        return deployIfAbsent(
                engineClient, officeId, deploymentName, ArticleCycleProcess.RESOURCE_NAME, bpmn);
    }

    public static Result deployIfAbsent(EngineClient engineClient,
                                        UUID officeId,
                                        String deploymentName,
                                        String resourceFileName,
                                        byte[] bpmn) {
        String tenantId = officeId.toString();
        if (!engineClient.findDeployments(tenantId, deploymentName).isEmpty()) {
            return new Result(Outcome.ALREADY_PRESENT, null);
        }
        EngineDeployment deployment = engineClient.deploy(
                tenantId, deploymentName, resourceFileName, bpmn);
        return new Result(Outcome.DEPLOYED, deployment);
    }
}
