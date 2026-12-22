// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Replaces a plain-text span inside a paragraph or heading block's inline {@code content}.
 */
public final class InlineTextQuoteReplacer {

    private InlineTextQuoteReplacer() {
    }

    public static boolean replaceInBlock(ObjectNode block, int startOffset, int endOffset, String replacement) {
        if (block == null) {
            return false;
        }
        String type = block.path("type").asString();
        if (!"paragraph".equals(type) && !"heading".equals(type)) {
            return false;
        }
        if (startOffset < 0 || endOffset < startOffset) {
            return false;
        }
        JsonNode content = block.get("content");
        if (content == null || !content.isArray()) {
            return false;
        }
        List<Segment> segments = flattenInline(content);
        int totalLen = segments.stream().mapToInt(s -> s.length()).sum();
        if (endOffset > totalLen) {
            return false;
        }
        int cursor = 0;
        int firstIndex = -1;
        int lastIndex = -1;
        int startInFirst = 0;
        int endInLast = 0;
        JsonNode marksFromFirst = null;
        for (int i = 0; i < segments.size(); i++) {
            Segment seg = segments.get(i);
            int segEnd = cursor + seg.length();
            if (firstIndex < 0 && startOffset < segEnd) {
                firstIndex = i;
                startInFirst = startOffset - cursor;
                marksFromFirst = seg.marks();
            }
            if (endOffset > cursor && endOffset <= segEnd) {
                lastIndex = i;
                endInLast = endOffset - cursor;
                break;
            }
            cursor = segEnd;
        }
        if (firstIndex < 0 || lastIndex < 0) {
            return false;
        }

        ArrayNode newContent = block.arrayNode();
        for (int i = 0; i < firstIndex; i++) {
            newContent.add(copyNode(segments.get(i).node()));
        }
        Segment first = segments.get(firstIndex);
        if (startInFirst > 0) {
            newContent.add(textNode(first.node(), first.text().substring(0, startInFirst), first.marks()));
        }
        String rep = replacement == null ? "" : replacement;
        if (!rep.isEmpty()) {
            newContent.add(textNode(first.node(), rep, marksFromFirst));
        }
        Segment last = segments.get(lastIndex);
        if (endInLast < last.length()) {
            newContent.add(textNode(last.node(), last.text().substring(endInLast), last.marks()));
        }
        for (int i = lastIndex + 1; i < segments.size(); i++) {
            newContent.add(copyNode(segments.get(i).node()));
        }
        block.set("content", newContent);
        return true;
    }

    private static List<Segment> flattenInline(JsonNode content) {
        List<Segment> segments = new ArrayList<>();
        for (JsonNode child : content) {
            if (!child.isObject()) {
                continue;
            }
            String childType = child.path("type").asString();
            if ("text".equals(childType)) {
                segments.add(new Segment(child, child.path("text").asString(""), child.get("marks")));
            } else if ("hardBreak".equals(childType)) {
                segments.add(new Segment(child, "\n", null));
            }
        }
        return segments;
    }

    private static ObjectNode textNode(JsonNode template, String text, JsonNode marks) {
        ObjectNode node = (ObjectNode) template.deepCopy();
        node.put("type", "text");
        node.put("text", text);
        if (marks != null && marks.isArray() && !marks.isEmpty()) {
            node.set("marks", marks.deepCopy());
        } else {
            node.remove("marks");
        }
        return node;
    }

    private static JsonNode copyNode(JsonNode node) {
        return node.deepCopy();
    }

    private record Segment(JsonNode node, String text, JsonNode marks) {
        int length() {
            return text.length();
        }
    }
}