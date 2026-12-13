// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * Rejects unknown node and mark types before block-id normalization (closed lists from the contract).
 */
final class DocumentStructureChecker {

    void check(JsonNode root) {
        checkNode(root, "");
    }

    private void checkNode(JsonNode node, String pointer) {
        if (!node.isObject()) {
            return;
        }
        JsonNode typeNode = node.get("type");
        if (typeNode == null || !typeNode.isString()) {
            return;
        }
        String type = typeNode.asString();
        if (!DocumentContract.NODE_TYPES.contains(type)) {
            throw unknownNode(type, pointer + "/type");
        }
        if ("text".equals(type)) {
            checkMarks(node.get("marks"), pointer + "/marks");
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (int i = 0; i < content.size(); i++) {
                checkNode(content.get(i), pointer + "/content/" + i);
            }
        }
    }

    private static void checkMarks(JsonNode marks, String pointer) {
        if (marks == null || marks.isNull()) {
            return;
        }
        if (!marks.isArray()) {
            return;
        }
        for (int i = 0; i < marks.size(); i++) {
            JsonNode mark = marks.get(i);
            if (!mark.isObject()) {
                continue;
            }
            JsonNode typeNode = mark.get("type");
            if (typeNode == null || !typeNode.isString()) {
                continue;
            }
            String markType = typeNode.asString();
            if (!DocumentContract.MARK_TYPES.contains(markType)) {
                throw unknownNode(markType, pointer + "/" + i + "/type");
            }
        }
    }

    private static DocumentValidationException unknownNode(String type, String pointer) {
        String message = "Unknown node or mark type \"" + type + "\" at " + pointer;
        return new DocumentValidationException(
                DocumentErrorCode.UNKNOWN_NODE,
                message,
                List.of(new DocumentValidationDetail(message, pointer)));
    }
}