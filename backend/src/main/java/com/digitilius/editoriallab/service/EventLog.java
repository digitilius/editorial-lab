// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.events.DomainEventSsePublisher;
import com.digitilius.editoriallab.security.CurrentUserService;
import io.jmix.core.DataManager;
import io.jmix.core.Messages;
import io.jmix.core.TimeSource;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component("editlab_EventLog")
public class EventLog {

    private static final Locale SUMMARY_LOCALE = Locale.forLanguageTag("ru");

    /** Column length of {@code EDITLAB_EVENT.SUMMARY}. */
    static final int SUMMARY_MAX_LENGTH = 500;

    private final DataManager dataManager;
    private final TimeSource timeSource;
    private final ObjectMapper objectMapper;
    private final Messages messages;
    private final CurrentUserService currentUserService;
    private final MembershipService membershipService;
    private final DomainEventSsePublisher domainEventSsePublisher;

    public EventLog(DataManager dataManager,
                    TimeSource timeSource,
                    ObjectMapper objectMapper,
                    Messages messages,
                    CurrentUserService currentUserService,
                    MembershipService membershipService,
                    DomainEventSsePublisher domainEventSsePublisher) {
        this.dataManager = dataManager;
        this.timeSource = timeSource;
        this.objectMapper = objectMapper;
        this.messages = messages;
        this.currentUserService = currentUserService;
        this.membershipService = membershipService;
        this.domainEventSsePublisher = domainEventSsePublisher;
    }

    /**
     * Actor for domain events: the current user's active membership in the office, or {@code null} when
     * there is no authenticated user (for example seed or system code).
     */
    @Nullable
    public Membership resolveActor(UUID officeId) {
        return currentUserService.findUserId()
                .flatMap(userId -> membershipService.findActiveMembership(userId, officeId))
                .orElse(null);
    }

    @Transactional
    public Event append(EventType type,
                        EditorialOffice office,
                        @Nullable Article article,
                        @Nullable Membership actor,
                        @Nullable String targetType,
                        @Nullable UUID targetId,
                        @Nullable Map<String, Object> payload) {
        if (article != null) {
            UUID articleOfficeId = article.getOffice() == null ? null : article.getOffice().getId();
            UUID officeId = office == null ? null : office.getId();
            if (!Objects.equals(articleOfficeId, officeId)) {
                throw new IllegalArgumentException("Event office must match the article office");
            }
        }

        Event event = dataManager.create(Event.class);
        event.setOffice(office);
        event.setArticle(article);
        event.setActor(actor);
        event.setAt(timeSource.now().toOffsetDateTime());
        event.setType(type);
        event.setSummary(buildSummary(type, article, payload));
        event.setTargetType(targetType);
        event.setTargetId(targetId);
        event.setPayload(serializePayload(payload));
        Event saved = dataManager.save(event);
        if (type == EventType.ARTICLE_CHANGED) {
            domainEventSsePublisher.publishArticleChanged(office, article);
        } else if (type == EventType.ACTION_CREATED && targetId != null) {
            domainEventSsePublisher.publishActionCreated(office, article, targetId);
        } else if ((type == EventType.RUN_FINISHED || type == EventType.RUN_FAILED) && targetId != null) {
            domainEventSsePublisher.publishRunFinished(office, article, targetId);
        } else if (type == EventType.BYOK_KEY_FAILED && targetId != null) {
            domainEventSsePublisher.publishByokKeyFailed(office, targetId);
        }
        return saved;
    }

    private String buildSummary(EventType type, @Nullable Article article, @Nullable Map<String, Object> payload) {
        String key = "eventSummary." + type.getId();
        if (type == EventType.ACTION_CREATED && article == null) {
            key = "eventSummary.action.created.subject";
        }
        String template = messages.getMessage(key, SUMMARY_LOCALE);
        String summary;
        if (article != null && article.getTitle() != null) {
            summary = MessageFormat.format(template, article.getTitle());
        } else if (type == EventType.ACTION_CREATED && payload != null) {
            Object title = payload.get("subjectTitle");
            summary = title != null ? MessageFormat.format(template, title.toString()) : template;
        } else {
            summary = template;
        }
        // Long article titles must not overflow the column; the summary is a short display text.
        return summary.length() <= SUMMARY_MAX_LENGTH
                ? summary
                : summary.substring(0, SUMMARY_MAX_LENGTH - 1) + "…";
    }

    @Nullable
    private String serializePayload(@Nullable Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Event payload cannot be serialized to JSON", e);
        }
    }
}