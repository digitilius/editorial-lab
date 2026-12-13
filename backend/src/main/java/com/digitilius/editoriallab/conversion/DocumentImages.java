// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Removes images from a document: a figure whose image is dropped becomes a paragraph with its caption
 * text, or disappears when it has no caption.
 */
public final class DocumentImages {

    private DocumentImages() {
    }

    public static void drop(ObjectNode node, Predicate<UUID> dropped, ObjectMapper objectMapper) {
        if (!(node.get("content") instanceof ArrayNode content)) {
            return;
        }
        ArrayNode result = objectMapper.createArrayNode();
        for (JsonNode child : content) {
            if ("figure".equals(child.path("type").asString("")) && isDropped(child, dropped)) {
                for (JsonNode part : child.path("content")) {
                    if ("figcaption".equals(part.path("type").asString("")) && !part.path("content").isEmpty()) {
                        ObjectNode paragraph = objectMapper.createObjectNode();
                        paragraph.put("type", "paragraph");
                        if (part.has("attrs")) {
                            paragraph.set("attrs", part.get("attrs").deepCopy());
                        }
                        paragraph.set("content", part.get("content").deepCopy());
                        result.add(paragraph);
                    }
                }
            } else {
                if (child instanceof ObjectNode object) {
                    drop(object, dropped, objectMapper);
                }
                result.add(child);
            }
        }
        node.set("content", result);
    }

    private static boolean isDropped(JsonNode figure, Predicate<UUID> dropped) {
        for (JsonNode part : figure.path("content")) {
            if ("image".equals(part.path("type").asString(""))) {
                String mediaId = part.path("attrs").path("mediaId").asString("");
                try {
                    return dropped.test(UUID.fromString(mediaId));
                } catch (IllegalArgumentException exception) {
                    return true;
                }
            }
        }
        return false;
    }
}
