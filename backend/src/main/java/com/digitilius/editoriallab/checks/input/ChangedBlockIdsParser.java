// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import org.springframework.lang.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashSet;
import java.util.Set;

/** Parses {@code CheckRun.blockIds} JSON into a set of block ids. */
public final class ChangedBlockIdsParser {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ChangedBlockIdsParser() {}

    public static Set<String> parse(@Nullable String blockIdsJson) {
        if (blockIdsJson == null || blockIdsJson.isBlank()) {
            return Set.of();
        }
        JsonNode root;
        try {
            root = JSON.readTree(blockIdsJson);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("blockIds must be a JSON array of strings", e);
        }
        if (!root.isArray()) {
            throw new IllegalArgumentException("blockIds must be a JSON array of strings");
        }
        Set<String> ids = new LinkedHashSet<>();
        for (JsonNode element : root) {
            if (!element.isString()) {
                throw new IllegalArgumentException("blockIds must be a JSON array of strings");
            }
            ids.add(element.asString());
        }
        return Set.copyOf(ids);
    }
}