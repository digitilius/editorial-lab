// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.digitilius.editoriallab.llm.JsonSchema;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PlatformWriterSchemaLoaderTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final PlatformWriterSchemaLoader loader = new PlatformWriterSchemaLoader();

    @ParameterizedTest
    @MethodSource("productionSchemas")
    void eachProductionSchemaLoadsAndValidatesMinimalInstance(String baseName, String minimalValidJson) throws Exception {
        JsonSchema schema = loader.load(baseName);
        assertThat(schema).isNotNull();
        assertThat(schema.canonicalJson()).isEqualTo(PlatformWriterSchemaLoader.readClasspathUtf8(baseName));
        JsonNode node = OBJECT_MAPPER.readTree(minimalValidJson);
        var errors = REGISTRY.getSchema(schema.canonicalJson(), InputFormat.JSON).validate(node);
        assertThat(errors).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidSamples")
    void invalidInstanceFailsValidation(String baseName, String invalidJson) throws Exception {
        JsonSchema schema = loader.load(baseName);
        JsonNode node = OBJECT_MAPPER.readTree(invalidJson);
        var errors = REGISTRY.getSchema(schema.canonicalJson(), InputFormat.JSON).validate(node);
        assertThat(errors).isNotEmpty();
    }

    static Stream<Arguments> productionSchemas() {
        return Stream.of(
                Arguments.of(
                        "writer-outline",
                        "{\"thesis\":\"t\",\"items\":[{\"text\":\"раздел\",\"children\":[]}]}"),
                Arguments.of(
                        "writer-draft",
                        "{\"document\":{\"type\":\"doc\",\"attrs\":{\"schemaVersion\":1},"
                                + "\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"Абзац\"}]}]}}"),
                Arguments.of("writer-block-edits", "{\"changes\":[]}"),
                Arguments.of(
                        "chat-structured",
                        "{\"text\":\"Ответ\",\"proposedChange\":null,\"authorFactRequests\":[]}"));
    }

    static Stream<Arguments> invalidSamples() {
        return Stream.of(
                Arguments.of("writer-outline", "{}"),
                Arguments.of("writer-block-edits", "{}"),
                Arguments.of("chat-structured", "{\"text\":\"x\"}"));
    }

    @ParameterizedTest
    @MethodSource("productionSchemas")
    void schemaFileEndsWithJsonExtensionIgnored(String baseName, String ignored) {
        assertThat(loader.load(baseName + ".json").canonicalJson()).isEqualTo(loader.load(baseName).canonicalJson());
    }

    @org.junit.jupiter.api.Test
    void unknownSchemaFailsFast() {
        assertThatThrownBy(() -> loader.load("missing"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing writer output schema");
    }
}