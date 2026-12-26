// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.WorkActionType;

import java.util.Optional;

/**
 * Names shared with the digest-cycle BPMN ({@code processes/digestCycle.bpmn}, process key
 * {@value #PROCESS_KEY}). Design source: {@code docs/process/bpms-digest.bpmn}.
 */
public final class DigestCycleProcess {

    public static final String PROCESS_KEY = "digestCycle";
    public static final String RESOURCE = "processes/digestCycle.bpmn";
    public static final String RESOURCE_NAME = "digestCycle.bpmn";
    public static final String DEPLOYMENT_PREFIX = "digestCycle-";

    public static String deploymentNameForSha256(String sha256Hex) {
        if (sha256Hex == null || sha256Hex.length() < 12) {
            throw new IllegalArgumentException("sha256 hex must be at least 12 characters");
        }
        return DEPLOYMENT_PREFIX + sha256Hex.substring(0, 12);
    }

    public static final String TASK_SELECT = "tSelect";

    public static final String VAR_DIGEST_ID = "digestId";
    public static final String VAR_OFFICE_ID = "officeId";
    public static final String VAR_AGENT_ID = "agentId";
    public static final String VAR_HAS_CANDIDATES = "hasCandidates";

    public static final String ELEMENT_ST_COLLECT = "stCollect";

    public static final String TOPIC_DIGEST_COLLECT = "digest.collect";

    private DigestCycleProcess() {
    }

    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return TASK_SELECT.equals(taskDefinitionKey) ? Optional.of(WorkActionType.DIGEST_SELECT) : Optional.empty();
    }
}