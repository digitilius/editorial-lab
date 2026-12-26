// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.service.glossary.GlossaryDecisionService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GlossaryApplyHandler implements ExternalJobHandler {

    private static final Logger log = LoggerFactory.getLogger(GlossaryApplyHandler.class);

    private final TranslationJobSupport translationJobSupport;
    private final GlossaryJobSupport glossaryJobSupport;
    private final GlossaryDecisionService glossaryDecisionService;

    GlossaryApplyHandler(TranslationJobSupport translationJobSupport,
                         GlossaryJobSupport glossaryJobSupport,
                         GlossaryDecisionService glossaryDecisionService) {
        this.translationJobSupport = translationJobSupport;
        this.glossaryJobSupport = glossaryJobSupport;
        this.glossaryDecisionService = glossaryDecisionService;
    }

    @Override
    public String topic() {
        return TranslationCycleProcess.TOPIC_GLOSSARY_APPLY;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        String elementId = context.elementId();
        if ("stGlossary".equals(elementId)) {
            return handleTranslationStub(context);
        }
        if (GlossaryTermApprovalProcess.ELEMENT_ST_APPLY.equals(elementId)) {
            return handleTermApprovalApply(context);
        }
        log.warn("glossary.apply job {} has unsupported elementId {}; completing without changes",
                context.jobId(), elementId);
        return ExternalJobResult.EMPTY;
    }

    private ExternalJobResult handleTranslationStub(ExternalJobContext context) throws ExternalJobPermanentFailureException {
        UUID officeId = context.officeId();
        UUID articleId = translationJobSupport.resolveArticleId(context);
        Article article = translationJobSupport.loadArticleForOffice(articleId, officeId);
        log.info("glossary.apply stub completed for article {} in office {}", article.getId(), officeId);
        return ExternalJobResult.EMPTY;
    }

    private ExternalJobResult handleTermApprovalApply(ExternalJobContext context)
            throws ExternalJobPermanentFailureException {
        UUID officeId = context.officeId();
        UUID entryId = glossaryJobSupport.resolveEntryId(context);
        glossaryJobSupport.loadEntryForOffice(entryId, officeId);

        String rationale = stringVariable(context, GlossaryTermApprovalProcess.VAR_DECISION_RATIONALE);
        UUID decidedBy = uuidVariable(context, GlossaryTermApprovalProcess.VAR_DECIDED_BY_MEMBERSHIP_ID);
        String sourceTaskId = stringVariable(context, GlossaryTermApprovalProcess.VAR_SOURCE_TASK_ID);

        glossaryDecisionService.applyApprovedFromWorker(entryId, officeId, rationale, decidedBy, sourceTaskId);
        return ExternalJobResult.EMPTY;
    }

    private static String stringVariable(ExternalJobContext context, String name) {
        Object raw = context.variables().get(name);
        return raw == null ? null : raw.toString();
    }

    private static UUID uuidVariable(ExternalJobContext context, String name)
            throws ExternalJobPermanentFailureException {
        String text = stringVariable(context, name);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text.strip());
        } catch (IllegalArgumentException exception) {
            throw new ExternalJobPermanentFailureException("Invalid " + name + ": " + text, exception);
        }
    }
}