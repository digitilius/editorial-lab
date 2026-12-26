// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GlossaryApplyHandler implements ExternalJobHandler {

    private static final Logger log = LoggerFactory.getLogger(GlossaryApplyHandler.class);

    private final TranslationJobSupport translationJobSupport;

    GlossaryApplyHandler(TranslationJobSupport translationJobSupport) {
        this.translationJobSupport = translationJobSupport;
    }

    @Override
    public String topic() {
        return TranslationCycleProcess.TOPIC_GLOSSARY_APPLY;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        translationJobSupport.requireElementId(context, "stGlossary");
        UUID officeId = context.officeId();
        UUID articleId = translationJobSupport.resolveArticleId(context);
        Article article = translationJobSupport.loadArticleForOffice(articleId, officeId);
        log.info("glossary.apply stub completed for article {} in office {}", article.getId(), officeId);
        return ExternalJobResult.EMPTY;
    }
}