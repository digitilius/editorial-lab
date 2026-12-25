// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;

import java.util.Map;

public final class GlossaryTermApprovalBpmnContract {

    public static final String PROCESS_KEY = GlossaryTermApprovalProcess.PROCESS_KEY;

    public static final Map<String, String> FLOW_NODES =
            Map.ofEntries(
                    Map.entry("start", "startEvent"),
                    Map.entry("tApproveTerm", "userTask"),
                    Map.entry("gwTermDecision", "exclusiveGateway"),
                    Map.entry("endRejected", "endEvent"),
                    Map.entry("stApply", "serviceTask"),
                    Map.entry("endApproved", "endEvent"));

    public static final Map<String, String> EXTERNAL_WORKER_TOPICS = Map.of("stApply", "glossary.apply");

    private GlossaryTermApprovalBpmnContract() {
    }
}