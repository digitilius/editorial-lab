// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import org.slf4j.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public final class TypographyRulesConfigParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypographyRulesConfig DEFAULTS = new TypographyRulesConfig(true, true, true);

    private TypographyRulesConfigParser() {}

    public static TypographyRulesConfig parse(String json, Logger log) {
        if (json == null || json.isBlank()) {
            return DEFAULTS;
        }
        try {
            JsonNode root = MAPPER.readTree(json.trim());
            if (root == null || !root.isObject()) {
                return DEFAULTS;
            }
            boolean quotesRu = parseQuotes(root.get("quotes"));
            boolean dash = parseBoolean(root.get("dash"), true);
            boolean nbsp = parseBoolean(root.get("nbsp"), true);
            return new TypographyRulesConfig(quotesRu, dash, nbsp);
        } catch (JacksonException e) {
            if (log != null) {
                log.warn("Invalid typographyRules JSON, using defaults: {}", e.getMessage());
            }
            return DEFAULTS;
        }
    }

    private static boolean parseQuotes(JsonNode node) {
        if (node == null || node.isNull()) {
            return true;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isTextual()) {
            return "ru".equalsIgnoreCase(node.stringValue());
        }
        return true;
    }

    private static boolean parseBoolean(JsonNode node, boolean defaultValue) {
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        return defaultValue;
    }
}