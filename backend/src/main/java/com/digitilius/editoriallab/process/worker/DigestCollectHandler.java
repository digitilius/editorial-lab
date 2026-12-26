// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.digest.DigestCollectService;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.service.AgentIdentityService;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class DigestCollectHandler implements ExternalJobHandler {

    private final DigestJobSupport digestJobSupport;
    private final DigestCollectService digestCollectService;
    private final AgentIdentityService agentIdentityService;

    DigestCollectHandler(
            DigestJobSupport digestJobSupport,
            DigestCollectService digestCollectService,
            AgentIdentityService agentIdentityService) {
        this.digestJobSupport = digestJobSupport;
        this.digestCollectService = digestCollectService;
        this.agentIdentityService = agentIdentityService;
    }

    @Override
    public String topic() {
        return DigestCycleProcess.TOPIC_DIGEST_COLLECT;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        if (!DigestCycleProcess.ELEMENT_ST_COLLECT.equals(context.elementId())) {
            throw new ExternalJobPermanentFailureException(
                    "Unsupported digest.collect elementId: " + context.elementId());
        }
        UUID officeId = context.officeId();
        UUID digestId = digestJobSupport.resolveDigestId(context);
        Membership agent = agentIdentityService.ensureAgent(officeId);
        DigestCollectService.CollectOutcome outcome =
                digestCollectService.collect(digestId, officeId, agent.getId());
        return switch (outcome) {
            case NOT_FOUND -> throw new ExternalJobPermanentFailureException("Digest not found: " + digestId);
            case OFFICE_MISMATCH -> throw new ExternalJobPermanentFailureException(
                    "Digest " + digestId + " does not belong to office " + officeId);
            case IDEMPOTENT, SUCCESS -> new ExternalJobResult(Map.of(DigestCycleProcess.VAR_AGENT_ID, agent.getId().toString()));
        };
    }
}