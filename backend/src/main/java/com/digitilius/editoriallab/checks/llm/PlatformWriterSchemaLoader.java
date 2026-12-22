// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.llm.JsonSchema;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component("editlab_PlatformWriterSchemaLoader")
public final class PlatformWriterSchemaLoader {

    private static final String PATH_PREFIX = "writer/schemas/";

    private final ConcurrentHashMap<String, JsonSchema> cache = new ConcurrentHashMap<>();

    public PlatformWriterSchemaLoader() {}

    public JsonSchema load(String baseName) {
        String key = stripJsonSuffix(Objects.requireNonNull(baseName, "baseName"));
        return cache.computeIfAbsent(key, PlatformWriterSchemaLoader::loadUncached);
    }

    static String readClasspathUtf8(String baseName) {
        String resource = PATH_PREFIX + stripJsonSuffix(baseName) + ".json";
        try (InputStream in = PlatformWriterSchemaLoader.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing writer output schema: " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read schema " + resource, e);
        }
    }

    private static JsonSchema loadUncached(String baseName) {
        return new JsonSchema(readClasspathUtf8(baseName));
    }

    private static String stripJsonSuffix(String baseName) {
        if (baseName.endsWith(".json")) {
            return baseName.substring(0, baseName.length() - 5);
        }
        return baseName;
    }
}