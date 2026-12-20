// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
class StructuredOutputPipeline {

    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final ObjectMapper objectMapper;
    private final Map<String, Schema> schemaCache = new LinkedHashMap<>();

    StructuredOutputPipeline(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    <T> Optional<T> tryConvert(String rawContent, JsonSchema outputSchema, Class<T> outputType) {
        String jsonText = JsonResponseExtractor.extractJson(rawContent);
        if (jsonText == null) {
            return Optional.empty();
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(jsonText);
        } catch (Exception parseFailure) {
            return Optional.empty();
        }
        Schema schema = cachedSchema(outputSchema);
        List<Error> errors = schema.validate(node);
        if (!errors.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.treeToValue(node, outputType));
        } catch (Exception conversionFailure) {
            return Optional.empty();
        }
    }

    List<String> validationErrors(String rawContent, JsonSchema outputSchema) {
        String jsonText = JsonResponseExtractor.extractJson(rawContent);
        if (jsonText == null) {
            return List.of("Response is not JSON (expected object or array)");
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(jsonText);
        } catch (Exception parseFailure) {
            return List.of("Invalid JSON: " + parseFailure.getClass().getSimpleName());
        }
        Schema schema = cachedSchema(outputSchema);
        List<Error> errors = schema.validate(node);
        if (errors.isEmpty()) {
            return List.of();
        }
        List<String> messages = new ArrayList<>(errors.size());
        for (Error error : errors) {
            String pointer = error.getInstanceLocation().toString();
            messages.add(pointer + ": " + error.getMessage());
        }
        return messages;
    }

    private Schema cachedSchema(JsonSchema outputSchema) {
        String key = outputSchema.canonicalJson();
        return schemaCache.computeIfAbsent(key, ignored -> outputSchema.parse(REGISTRY));
    }
}