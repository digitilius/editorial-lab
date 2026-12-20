// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.events;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.jmixsse.SseEventPublisher;
import com.digitilius.jmixsse.SseEventRequest;
import io.jmix.core.DataManager;
import io.jmix.core.FluentLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class DomainEventSsePublisherTest {

    private SseEventPublisher sseEventPublisher;
    private DataManager dataManager;
    private DomainEventSsePublisher publisher;

    @BeforeEach
    void setUp() {
        sseEventPublisher = mock(SseEventPublisher.class);
        dataManager = mock(DataManager.class);
        publisher = new DomainEventSsePublisher(sseEventPublisher, dataManager);
    }

    @Test
    void publishRunFinishedPublishesOfficeTopicAndPayload() {
        UUID officeId = UUID.randomUUID();
        UUID articleId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        EditorialOffice office = mock(EditorialOffice.class);
        when(office.getId()).thenReturn(officeId);

        Article article = mock(Article.class);
        when(article.getId()).thenReturn(articleId);
        when(article.getOffice()).thenReturn(office);

        publisher.publishRunFinished(office, article, runId);

        ArgumentCaptor<SseEventRequest> captor = ArgumentCaptor.forClass(SseEventRequest.class);
        verify(sseEventPublisher).publish(captor.capture());
        SseEventRequest request = captor.getValue();
        assertThat(request.getType()).isEqualTo(EventType.RUN_FINISHED.getId());
        assertThat(request.getTopic()).isEqualTo("office:" + officeId);
        assertThat(request.getPayload()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) request.getPayload();
        assertThat(payload)
                .containsEntry("type", EventType.RUN_FINISHED.getId())
                .containsEntry("articleId", articleId.toString())
                .containsEntry("officeId", officeId.toString())
                .containsEntry("runId", runId.toString());
    }

    @Test
    void publishRunFinishedWithoutArticleDoesNotPublish() {
        publisher.publishRunFinished(mock(EditorialOffice.class), null, UUID.randomUUID());
        verify(sseEventPublisher, never()).publish(any());
    }

    @Test
    void publishRunFinishedWithoutRunIdDoesNotPublish() {
        Article article = mock(Article.class);
        when(article.getId()).thenReturn(UUID.randomUUID());
        publisher.publishRunFinished(mock(EditorialOffice.class), article, null);
        verify(sseEventPublisher, never()).publish(any());
    }

    @Test
    void publishByokKeyFailedPublishesOfficeTopicAndPayload() {
        UUID officeId = UUID.randomUUID();
        UUID modelConnectionId = UUID.randomUUID();
        EditorialOffice office = mock(EditorialOffice.class);
        when(office.getId()).thenReturn(officeId);

        publisher.publishByokKeyFailed(office, modelConnectionId);

        ArgumentCaptor<SseEventRequest> captor = ArgumentCaptor.forClass(SseEventRequest.class);
        verify(sseEventPublisher).publish(captor.capture());
        SseEventRequest request = captor.getValue();
        assertThat(request.getType()).isEqualTo(EventType.BYOK_KEY_FAILED.getId());
        assertThat(request.getTopic()).isEqualTo("office:" + officeId);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) request.getPayload();
        assertThat(payload)
                .containsEntry("type", EventType.BYOK_KEY_FAILED.getId())
                .containsEntry("officeId", officeId.toString())
                .containsEntry("modelConnectionId", modelConnectionId.toString());
    }

    @Test
    void publishRunFinishedWithoutResolvableOfficeDoesNotPublish() {
        UUID articleId = UUID.randomUUID();
        Article article = mock(Article.class);
        when(article.getId()).thenReturn(articleId);
        when(article.getOffice()).thenReturn(null);

        FluentLoader<Article> loader = mock(FluentLoader.class);
        FluentLoader.ById<Article> byId = mock(FluentLoader.ById.class);
        when(dataManager.load(Article.class)).thenReturn(loader);
        when(loader.id(articleId)).thenReturn(byId);
        when(byId.fetchPlan(any(Consumer.class))).thenReturn(byId);
        when(byId.optional()).thenReturn(Optional.empty());

        publisher.publishRunFinished(null, article, UUID.randomUUID());

        verify(sseEventPublisher, never()).publish(any());
    }
}