// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

final class JsonResponseExtractor {

    private JsonResponseExtractor() {}

    static String extractJson(String rawContent) {
        if (rawContent == null) {
            return null;
        }
        String trimmed = stripMarkdownFence(rawContent.trim());
        if (trimmed.isEmpty()) {
            return null;
        }
        char first = trimmed.charAt(0);
        if (first != '{' && first != '[') {
            return null;
        }
        return trimmed;
    }

    private static String stripMarkdownFence(String text) {
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            if (firstLineEnd < 0) {
                return text.substring(3).trim();
            }
            String body = text.substring(firstLineEnd + 1);
            int closing = body.lastIndexOf("```");
            if (closing >= 0) {
                body = body.substring(0, closing);
            }
            return body.trim();
        }
        return text;
    }
}