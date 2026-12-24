// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import org.springframework.lang.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

public final class TypographyRulesConfigWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TypographyRulesConfigWriter() {}

    /**
     * Serializes the three known typography flags into JSON, preserving any unknown keys from {@code existingJson}.
     * Returns {@code null} when {@code keepBlank} is true (stored value was blank and UI still matches defaults).
     */
    @Nullable
    public static String serialize(
            TypographyRulesConfig config,
            @Nullable String existingJson,
            boolean keepBlank) {
        if (keepBlank) {
            return null;
        }
        ObjectNode root = readExistingObject(existingJson);
        if (config.quotesRu()) {
            root.put("quotes", "ru");
        } else {
            root.put("quotes", false);
        }
        root.put("dash", config.dash());
        root.put("nbsp", config.nbsp());
        return root.toString();
    }

    private static ObjectNode readExistingObject(@Nullable String existingJson) {
        if (existingJson == null || existingJson.isBlank()) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode parsed = MAPPER.readTree(existingJson.trim());
            if (parsed != null && parsed.isObject()) {
                return (ObjectNode) parsed.deepCopy();
            }
        } catch (JacksonException ignored) {
            // fall through to empty object
        }
        return MAPPER.createObjectNode();
    }
}