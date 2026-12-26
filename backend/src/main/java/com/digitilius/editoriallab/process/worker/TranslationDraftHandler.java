// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.translation.TranslationDraftService;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class TranslationDraftHandler implements ExternalJobHandler {

    private final TranslationJobSupport translationJobSupport;
    private final TranslationDraftService translationDraftService;
    private final AgentIdentityService agentIdentityService;

    TranslationDraftHandler(
            TranslationJobSupport translationJobSupport,
            TranslationDraftService translationDraftService,
            AgentIdentityService agentIdentityService) {
        this.translationJobSupport = translationJobSupport;
        this.translationDraftService = translationDraftService;
        this.agentIdentityService = agentIdentityService;
    }

    @Override
    public String topic() {
        return TranslationCycleProcess.TOPIC_TRANSLATION_DRAFT;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        translationJobSupport.requireElementId(context, TranslationCycleProcess.ELEMENT_ST_DRAFT);
        UUID officeId = context.officeId();
        UUID articleId = translationJobSupport.resolveArticleId(context);
        Membership agent = agentIdentityService.ensureAgent(officeId);
        translationDraftService.runDraft(articleId, officeId, context.jobId(), agent.getId());
        return ExternalJobResult.EMPTY;
    }
}