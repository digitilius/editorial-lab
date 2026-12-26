// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_ArticlePublicationJson")
public class ArticlePublicationJson {

    private final ObjectMapper objectMapper;

    public ArticlePublicationJson(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<?> raw = objectMapper.readValue(json, List.class);
            return raw.stream().map(String::valueOf).toList();
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid publication JSON array", exception);
        }
    }

    public String writeStringList(List<String> values) {
        List<String> safe = values == null ? List.of() : values;
        try {
            return objectMapper.writeValueAsString(safe);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Cannot serialize publication JSON array", exception);
        }
    }

    public static List<String> emptyIfNull(List<String> values) {
        return values == null ? Collections.emptyList() : values;
    }
}