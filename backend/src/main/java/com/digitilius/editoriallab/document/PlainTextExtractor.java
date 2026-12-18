// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds {@code plainText} and per-text-block ranges per {@code document-schema.md}.
 */
final class PlainTextExtractor {

    private final StringBuilder plain = new StringBuilder();
    private final Map<String, IntRange> blockRanges = new LinkedHashMap<>();
    private final List<TextBlockSlice> blocks = new ArrayList<>();
    private boolean firstTextBlock = true;

    PlainTextResult extract(JsonNode root) {
        walkBlocks(root);
        return new PlainTextResult(List.copyOf(blocks), plain.toString(), Map.copyOf(blockRanges));
    }

    private void walkBlocks(JsonNode node) {
        if (!node.isObject()) {
            return;
        }
        JsonNode typeNode = node.get("type");
        if (typeNode != null && typeNode.isString()) {
            String type = typeNode.asString();
            if (DocumentContract.TEXT_BLOCKS.contains(type)) {
                appendTextBlock(blockId(node), type, blockText(node));
                return;
            }
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                walkBlocks(child);
            }
        }
    }

    private void appendTextBlock(String blockId, String type, String text) {
        if (!firstTextBlock) {
            plain.append("\n\n");
        }
        firstTextBlock = false;
        int start = plain.length();
        plain.append(text);
        int end = plain.length();
        if (blockId != null) {
            blockRanges.put(blockId, new IntRange(start, end));
            blocks.add(new TextBlockSlice(blockId, type, text));
        }
    }

    static String blockText(JsonNode textBlock) {
        String type = textBlock.path("type").asString();
        if ("codeBlock".equals(type)) {
            return codeBlockText(textBlock);
        }
        return inlineText(textBlock.get("content"));
    }

    private static String inlineText(JsonNode content) {
        if (content == null || !content.isArray()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode child : content) {
            if (!child.isObject()) {
                continue;
            }
            String childType = child.path("type").asString();
            if ("text".equals(childType)) {
                sb.append(child.path("text").asString(""));
            } else if ("hardBreak".equals(childType)) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static String codeBlockText(JsonNode codeBlock) {
        JsonNode content = codeBlock.get("content");
        if (content == null || !content.isArray()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode child : content) {
            if (child.isObject() && "text".equals(child.path("type").asString())) {
                sb.append(child.path("text").asString(""));
            }
        }
        return sb.toString();
    }

    private static String blockId(JsonNode block) {
        JsonNode attrs = block.get("attrs");
        if (attrs != null && attrs.isObject()) {
            JsonNode id = attrs.get("blockId");
            if (id != null && id.isString()) {
                return id.asString();
            }
        }
        return null;
    }

    record PlainTextResult(List<TextBlockSlice> blocks, String plainText, Map<String, IntRange> blockRanges) {}
}