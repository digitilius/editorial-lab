// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.jmixsse.SseEventPublisher;
import com.digitilius.jmixsse.SseEventRequest;
import io.jmix.core.DataManager;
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
    private final DataManager dataManager;

    public DomainEventSsePublisher(SseEventPublisher sseEventPublisher, DataManager dataManager) {
        this.sseEventPublisher = sseEventPublisher;
        this.dataManager = dataManager;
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

    /** Publishes {@code action.created} for a new work action of an article. */
    public void publishActionCreated(@Nullable EditorialOffice office, @Nullable Article article, UUID actionId) {
        if (article == null || article.getId() == null) {
            return;
        }
        UUID officeId = resolveOfficeId(office, article);
        if (officeId == null) {
            return;
        }
        Map<String, Object> payload = Map.of(
                "type", EventType.ACTION_CREATED.getId(),
                "articleId", article.getId().toString(),
                "officeId", officeId.toString(),
                "actionId", actionId.toString());
        sseEventPublisher.publish(SseEventRequest.builder(EventType.ACTION_CREATED.getId())
                .topic("office:" + officeId)
                .payload(payload)
                .build());
    }

    public void publishRunFinished(@Nullable EditorialOffice office, @Nullable Article article, @Nullable UUID runId) {
        if (article == null || article.getId() == null || runId == null) {
            return;
        }
        UUID officeId = resolveOfficeId(office, article);
        if (officeId == null) {
            return;
        }
        Map<String, Object> payload = Map.of(
                "type", EventType.RUN_FINISHED.getId(),
                "articleId", article.getId().toString(),
                "officeId", officeId.toString(),
                "runId", runId.toString());
        sseEventPublisher.publish(SseEventRequest.builder(EventType.RUN_FINISHED.getId())
                .topic("office:" + officeId)
                .payload(payload)
                .build());
    }

    public void publishByokKeyFailed(@Nullable EditorialOffice office, UUID modelConnectionId) {
        if (office == null || office.getId() == null || modelConnectionId == null) {
            return;
        }
        UUID officeId = office.getId();
        Map<String, Object> payload = Map.of(
                "type", EventType.BYOK_KEY_FAILED.getId(),
                "officeId", officeId.toString(),
                "modelConnectionId", modelConnectionId.toString());
        sseEventPublisher.publish(SseEventRequest.builder(EventType.BYOK_KEY_FAILED.getId())
                .topic("office:" + officeId)
                .payload(payload)
                .build());
    }

    @Nullable
    private UUID resolveOfficeId(@Nullable EditorialOffice office, Article article) {
        if (office != null && office.getId() != null) {
            return office.getId();
        }
        EditorialOffice articleOffice = article.getOffice();
        if (articleOffice != null && articleOffice.getId() != null) {
            return articleOffice.getId();
        }
        return dataManager.load(Article.class)
                .id(article.getId())
                .fetchPlan(fp -> fp.add("office"))
                .optional()
                .map(Article::getOffice)
                .map(EditorialOffice::getId)
                .orElse(null);
    }
}