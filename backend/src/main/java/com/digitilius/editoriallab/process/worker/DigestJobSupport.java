// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineHistoricProcessInstance;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component("editlab_DigestJobSupport")
public class DigestJobSupport {

    private final EngineClient engineClient;

    public DigestJobSupport(EngineClient engineClient) {
        this.engineClient = engineClient;
    }

    public UUID resolveDigestId(ExternalJobContext context) throws ExternalJobPermanentFailureException {
        Map<String, Object> variables = context.variables();
        Object raw = variables.get(DigestCycleProcess.VAR_DIGEST_ID);
        if (raw != null) {
            String text = raw.toString().strip();
            if (!text.isEmpty()) {
                try {
                    return UUID.fromString(text);
                } catch (IllegalArgumentException exception) {
                    throw new ExternalJobPermanentFailureException("Invalid digestId: " + text, exception);
                }
            }
        }
        String processInstanceId = context.processInstanceId();
        Optional<String> businessKey = engineClient
                .getProcessInstance(processInstanceId)
                .map(EngineProcessInstance::businessKey);
        if (businessKey.isEmpty() || businessKey.get().isBlank()) {
            businessKey = engineClient
                    .getHistoricProcessInstance(processInstanceId)
                    .map(EngineHistoricProcessInstance::businessKey);
        }
        String key = businessKey.orElse("").strip();
        if (key.isEmpty()) {
            throw new ExternalJobPermanentFailureException(
                    "External job " + context.jobId() + " has no digestId and no process business key");
        }
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException exception) {
            throw new ExternalJobPermanentFailureException("Invalid digest business key: " + key, exception);
        }
    }
}