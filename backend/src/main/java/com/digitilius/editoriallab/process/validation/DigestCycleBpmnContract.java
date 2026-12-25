// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.DigestCycleProcess;

import java.util.Map;

public final class DigestCycleBpmnContract {

    public static final String PROCESS_KEY = DigestCycleProcess.PROCESS_KEY;

    public static final Map<String, String> FLOW_NODES =
            Map.ofEntries(
                    Map.entry("start", "startEvent"),
                    Map.entry("stCollect", "serviceTask"),
                    Map.entry("tSelect", "userTask"),
                    Map.entry("gwCandidates", "exclusiveGateway"),
                    Map.entry("endNoCandidates", "endEvent"),
                    Map.entry("endDone", "endEvent"));

    public static final Map<String, String> EXTERNAL_WORKER_TOPICS = Map.of("stCollect", "digest.collect");

    private DigestCycleBpmnContract() {
    }
}