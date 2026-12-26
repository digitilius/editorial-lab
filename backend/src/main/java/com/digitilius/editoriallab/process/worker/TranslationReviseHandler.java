// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.translation.TranslationReviseService;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class TranslationReviseHandler implements ExternalJobHandler {

    private final TranslationJobSupport translationJobSupport;
    private final TranslationReviseService translationReviseService;
    private final AgentIdentityService agentIdentityService;

    TranslationReviseHandler(
            TranslationJobSupport translationJobSupport,
            TranslationReviseService translationReviseService,
            AgentIdentityService agentIdentityService) {
        this.translationJobSupport = translationJobSupport;
        this.translationReviseService = translationReviseService;
        this.agentIdentityService = agentIdentityService;
    }

    @Override
    public String topic() {
        return TranslationCycleProcess.TOPIC_TRANSLATION_REVISE;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        translationJobSupport.requireElementId(context, TranslationCycleProcess.ELEMENT_ST_REVISE);
        UUID officeId = context.officeId();
        UUID articleId = translationJobSupport.resolveArticleId(context);
        Membership agent = agentIdentityService.ensureAgent(officeId);
        translationReviseService.runRevise(articleId, officeId, context.jobId(), agent.getId());
        return ExternalJobResult.EMPTY;
    }
}