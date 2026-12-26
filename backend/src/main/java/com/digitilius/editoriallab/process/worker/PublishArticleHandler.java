// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.publication.PublishExternalWorker;
import org.springframework.stereotype.Component;

@Component
public class PublishArticleHandler implements ExternalJobHandler {

    private final PublishExternalWorker publishExternalWorker;

    PublishArticleHandler(PublishExternalWorker publishExternalWorker) {
        this.publishExternalWorker = publishExternalWorker;
    }

    @Override
    public String topic() {
        return TranslationCycleProcess.TOPIC_PUBLISH_ARTICLE;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        return publishExternalWorker.publish(context);
    }
}
