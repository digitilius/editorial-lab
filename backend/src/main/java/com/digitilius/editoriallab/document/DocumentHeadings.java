// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

/**
 * Resolves publication titles from the first top-level heading in a stored document.
 */
public final class DocumentHeadings {

    private DocumentHeadings() {}

    /**
     * Plain text of the first top-level heading at levels 1–4 with non-blank text, or {@code ""} when the
     * document does not start with such a heading.
     */
    public static String firstHeadingPlainText(JsonNode document) {
        JsonNode first = firstTopLevelBlock(document);
        if (first == null || !isPublicationHeading(first)) {
            return "";
        }
        return PlainTextExtractor.blockText(first).strip();
    }

    /**
     * Deep copy of {@code document} without the leading title heading when {@code titleFromFirstHeading}
     * is true. If that would remove the only content block, the original node is returned unchanged.
     */
    public static JsonNode documentForPublicationBody(JsonNode document, boolean titleFromFirstHeading) {
        if (!titleFromFirstHeading) {
            return document;
        }
        JsonNode first = firstTopLevelBlock(document);
        if (first == null || !isPublicationHeading(first)) {
            return document;
        }
        JsonNode content = document.get("content");
        if (content == null || !content.isArray() || content.size() <= 1) {
            return document;
        }
        JsonNode copy = document.deepCopy();
        ArrayNode contentCopy = (ArrayNode) copy.get("content");
        contentCopy.remove(0);
        return copy;
    }

    private static JsonNode firstTopLevelBlock(JsonNode document) {
        if (document == null || !document.isObject()) {
            return null;
        }
        JsonNode content = document.get("content");
        if (content == null || !content.isArray() || content.isEmpty()) {
            return null;
        }
        return content.get(0);
    }

    private static boolean isPublicationHeading(JsonNode block) {
        if (!block.isObject() || !"heading".equals(block.path("type").asString())) {
            return false;
        }
        int level = block.path("attrs").path("level").asInt(0);
        return level >= 1 && level <= 4;
    }
}