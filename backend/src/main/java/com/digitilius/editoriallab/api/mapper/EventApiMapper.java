// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.ArticleRef;
import com.digitilius.editoriallab.api.generated.model.Event;
import com.digitilius.editoriallab.api.generated.model.EventType;
import com.digitilius.editoriallab.api.generated.model.MemberRef;
import com.digitilius.editoriallab.entity.Article;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

@Component("editlab_EventApiMapper")
public class EventApiMapper {

    private final ArticleApiMapper articleApiMapper;
    private final ObjectMapper objectMapper;

    public EventApiMapper(ArticleApiMapper articleApiMapper, ObjectMapper objectMapper) {
        this.articleApiMapper = articleApiMapper;
        this.objectMapper = objectMapper;
    }

    public Event toEvent(com.digitilius.editoriallab.entity.Event entity) {
        EventType apiType = EventType.fromValue(entity.getType().getId());
        Event model = new Event(entity.getId(), apiType, entity.getAt(), entity.getSummary());

        MemberRef actor = articleApiMapper.toMemberRef(entity.getActor());
        if (actor != null) {
            model.setActor(JsonNullable.of(actor));
        }

        Article article = entity.getArticle();
        if (article != null) {
            ArticleRef articleRef = articleApiMapper.toArticleRef(article);
            model.setArticle(JsonNullable.of(articleRef));
        }

        if (entity.getTargetType() != null) {
            model.setTargetType(JsonNullable.of(entity.getTargetType()));
        }
        if (entity.getTargetId() != null) {
            model.setTargetId(JsonNullable.of(entity.getTargetId()));
        }

        Object payload = parsePayload(entity.getPayload());
        if (payload != null) {
            model.setPayload(payload);
        }
        return model;
    }

    @Nullable
    public static com.digitilius.editoriallab.entity.EventType typeFromApi(@Nullable EventType value) {
        if (value == null) {
            return null;
        }
        com.digitilius.editoriallab.entity.EventType entityType =
                com.digitilius.editoriallab.entity.EventType.fromId(value.getValue());
        if (entityType == null) {
            throw new IllegalArgumentException("Unknown event type: " + value.getValue());
        }
        return entityType;
    }

    @Nullable
    private Object parsePayload(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored event payload is invalid JSON", exception);
        }
    }
}