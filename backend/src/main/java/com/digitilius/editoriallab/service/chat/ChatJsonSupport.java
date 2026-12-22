// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@Component("editlab_ChatJsonSupport")
public class ChatJsonSupport {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};
    private static final TypeReference<List<UUID>> UUID_LIST = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    public ChatJsonSupport(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public @Nullable String serializeStringList(@Nullable List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Failed to serialize blockRefs", e);
        }
    }

    public @Nullable String serializeUuidList(@Nullable List<UUID> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Failed to serialize findingRefs", e);
        }
    }

    public List<String> readStringList(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (JacksonException e) {
            return List.of();
        }
    }

    public List<UUID> readUuidList(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, UUID_LIST);
        } catch (JacksonException e) {
            return List.of();
        }
    }
}