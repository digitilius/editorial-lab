// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.jmixsse.SseEventPublisher;
import com.digitilius.jmixsse.SseEventRequest;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Maps domain {@code EventLog} records to SSE publications (journal payloads follow the OpenAPI {@code SseEvent} schema).
 */
@Component("editlab_DomainEventSsePublisher")
public class DomainEventSsePublisher {

    private final SseEventPublisher sseEventPublisher;

    public DomainEventSsePublisher(SseEventPublisher sseEventPublisher) {
        this.sseEventPublisher = sseEventPublisher;
    }

    public void publishArticleChanged(@Nullable EditorialOffice office, @Nullable Article article) {
        if (article == null || article.getId() == null) {
            return;
        }
        UUID officeId = resolveOfficeId(office, article);
        if (officeId == null) {
            return;
        }
        UUID articleId = article.getId();
        Map<String, Object> payload = Map.of(
                "type", EventType.ARTICLE_CHANGED.getId(),
                "articleId", articleId.toString(),
                "officeId", officeId.toString());
        sseEventPublisher.publish(SseEventRequest.builder(EventType.ARTICLE_CHANGED.getId())
                .topic("office:" + officeId)
                .payload(payload)
                .build());
    }

    @Nullable
    private static UUID resolveOfficeId(@Nullable EditorialOffice office, Article article) {
        if (office != null && office.getId() != null) {
            return office.getId();
        }
        EditorialOffice articleOffice = article.getOffice();
        return articleOffice == null ? null : articleOffice.getId();
    }
}