// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Collects the {@code mediaId} values of {@code image} nodes in a document.
 */
public final class MediaReferences {

    private MediaReferences() {
    }

    public static Set<UUID> collect(JsonNode document) {
        Set<UUID> ids = new LinkedHashSet<>();
        collect(document, ids);
        return ids;
    }

    private static void collect(JsonNode node, Set<UUID> ids) {
        if (node == null || !node.isObject()) {
            return;
        }
        if ("image".equals(node.path("type").asString(""))) {
            JsonNode mediaId = node.path("attrs").path("mediaId");
            if (mediaId.isString()) {
                try {
                    ids.add(UUID.fromString(mediaId.asString()));
                } catch (IllegalArgumentException exception) {
                    throw new DocumentValidationException(DocumentErrorCode.VALIDATION,
                            "image.mediaId is not a UUID: " + mediaId.asString());
                }
            }
        }
        for (JsonNode child : node.path("content")) {
            collect(child, ids);
        }
    }
}
