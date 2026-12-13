// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ensures every block node has a unique {@code blockId} matching {@code b_} + 10 chars {@code [0-9a-z]}.
 * First occurrence in depth-first pre-order keeps its id; later duplicates and invalid values get a new id.
 */
final class BlockIdNormalizer {

    private static final String BLOCK_ID_PREFIX = "b_";
    private static final int BLOCK_ID_SUFFIX_LENGTH = 10;
    private static final char[] BLOCK_ID_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();
    private static final Pattern BLOCK_ID = Pattern.compile(DocumentContract.BLOCK_ID_PATTERN);

    private final SecureRandom random;

    BlockIdNormalizer(SecureRandom random) {
        this.random = random;
    }

    /**
     * @return whether any {@code blockId} was created or replaced
     */
    boolean normalize(JsonNode root) {
        Set<String> seenInOrder = new HashSet<>();
        Set<String> allIds = new HashSet<>();
        // Reserve every existing valid id first, so a generated id never collides with a block further down.
        collectValidIds(root, allIds);
        boolean[] changed = {false};
        walk(root, seenInOrder, allIds, changed);
        return changed[0];
    }

    private void walk(JsonNode node, Set<String> seenInOrder, Set<String> allIds, boolean[] changed) {
        if (!node.isObject()) {
            return;
        }
        ObjectNode object = (ObjectNode) node;
        JsonNode typeNode = object.get("type");
        if (typeNode != null && typeNode.isString()) {
            String type = typeNode.asString();
            if (isBlockNode(type)) {
                String id = normalizeBlockId(object, seenInOrder, allIds);
                if (id != null) {
                    changed[0] = true;
                }
            }
        }
        JsonNode content = object.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                walk(child, seenInOrder, allIds, changed);
            }
        }
    }

    private static void collectValidIds(JsonNode node, Set<String> ids) {
        if (!node.isObject()) {
            return;
        }
        String id = readBlockId((ObjectNode) node);
        if (id != null && BLOCK_ID.matcher(id).matches()) {
            ids.add(id);
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                collectValidIds(child, ids);
            }
        }
    }

    private static boolean isBlockNode(String type) {
        return !DocumentContract.WITHOUT_BLOCK_ID.contains(type);
    }

    /**
     * @return non-null if the id was changed
     */
    private String normalizeBlockId(ObjectNode block, Set<String> seenInOrder, Set<String> allIds) {
        String current = readBlockId(block);
        boolean keep = current != null && BLOCK_ID.matcher(current).matches() && seenInOrder.add(current);
        if (keep) {
            allIds.add(current);
            return null;
        }
        String newId = generateUniqueId(allIds);
        allIds.add(newId);
        seenInOrder.add(newId);
        ObjectNode attrs = block.withObject("attrs");
        attrs.put("blockId", newId);
        return newId;
    }

    private static String readBlockId(ObjectNode block) {
        JsonNode attrs = block.get("attrs");
        if (attrs == null || !attrs.isObject()) {
            return null;
        }
        JsonNode idNode = attrs.get("blockId");
        if (idNode == null || idNode.isNull() || !idNode.isString()) {
            return null;
        }
        String id = idNode.asString();
        return id.isEmpty() ? null : id;
    }

    private String generateUniqueId(Set<String> forbidden) {
        while (true) {
            String candidate = BLOCK_ID_PREFIX + randomSuffix();
            if (!forbidden.contains(candidate)) {
                return candidate;
            }
        }
    }

    private String randomSuffix() {
        char[] chars = new char[BLOCK_ID_SUFFIX_LENGTH];
        for (int i = 0; i < BLOCK_ID_SUFFIX_LENGTH; i++) {
            chars[i] = BLOCK_ID_ALPHABET[random.nextInt(BLOCK_ID_ALPHABET.length)];
        }
        return new String(chars);
    }
}