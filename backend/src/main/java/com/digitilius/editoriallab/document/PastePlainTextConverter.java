// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds minimal ProseMirror JSON from pasted plain text ({@code document-schema.md}: paragraphs split
 * on blank lines, single newlines become {@code hardBreak}).
 */
public final class PastePlainTextConverter {

    private PastePlainTextConverter() {}

    public static String emptyDocumentJson(ObjectMapper objectMapper) {
        ObjectNode doc = documentShell(objectMapper);
        ArrayNode content = doc.putArray("content");
        content.addObject().put("type", "paragraph");
        return write(objectMapper, doc);
    }

    public static String fromPlainText(ObjectMapper objectMapper, String plainText) {
        if (plainText == null || plainText.isEmpty()) {
            return emptyDocumentJson(objectMapper);
        }
        String normalized = plainText.replace("\r\n", "\n").replace('\r', '\n');
        String[] paragraphChunks = normalized.split("\\n\\s*\\n+", -1);
        ObjectNode doc = documentShell(objectMapper);
        ArrayNode content = doc.putArray("content");
        for (String chunk : paragraphChunks) {
            ObjectNode paragraph = content.addObject();
            paragraph.put("type", "paragraph");
            if (!chunk.isEmpty()) {
                ArrayNode inline = paragraph.putArray("content");
                appendLinesWithHardBreaks(inline, chunk);
            }
        }
        return write(objectMapper, doc);
    }

    private static ObjectNode documentShell(ObjectMapper objectMapper) {
        ObjectNode doc = objectMapper.createObjectNode();
        doc.put("type", "doc");
        ObjectNode attrs = doc.putObject("attrs");
        attrs.put("schemaVersion", DocumentContract.SCHEMA_VERSION);
        return doc;
    }

    private static void appendLinesWithHardBreaks(ArrayNode inline, String paragraphText) {
        String[] lines = paragraphText.split("\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                inline.addObject().put("type", "text").put("text", lines[i]);
            }
            if (i < lines.length - 1) {
                inline.addObject().put("type", "hardBreak");
            }
        }
    }

    private static String write(ObjectMapper objectMapper, ObjectNode doc) {
        try {
            return objectMapper.writeValueAsString(doc);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize document", e);
        }
    }
}