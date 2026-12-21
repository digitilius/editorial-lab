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

class Step410LlmCheckSchemaLoaderTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final LlmCheckSchemaLoader loader = new LlmCheckSchemaLoader();

    @ParameterizedTest
    @MethodSource("productionSchemas")
    void eachProductionSchemaLoadsAndParses(String baseName, String minimalValidJson) throws Exception {
        JsonSchema schema = loader.load(baseName);
        assertThat(schema).isNotNull();
        assertThat(schema.canonicalJson()).isEqualTo(LlmCheckSchemaLoader.readClasspathUtf8(baseName));
        JsonNode node = OBJECT_MAPPER.readTree(minimalValidJson);
        var errors = REGISTRY.getSchema(schema.canonicalJson(), InputFormat.JSON).validate(node);
        assertThat(errors).isEmpty();
    }

    static Stream<Arguments> productionSchemas() {
        return Stream.of(
                Arguments.of(
                        "style-stamps",
                        "{\"items\":[{\"blockId\":\"b1\",\"quote\":\"x\",\"explanation\":\"y\"}]}"),
                Arguments.of(
                        "requirements-coverage",
                        "{\"items\":[{\"requirement\":\"r\",\"verdict\":\"met\",\"evidenceQuotes\":[]}]}"),
                Arguments.of(
                        "facts-inventory",
                        "{\"claims\":[{\"blockId\":\"b1\",\"quote\":\"q\",\"claim\":\"c\"}]}"),
                Arguments.of(
                        "facts-sources-verification",
                        "{\"claims\":[{\"id\":\"1\",\"status\":\"unverified\",\"snippet\":\"s\",\"explanation\":\"e\"}]}"));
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
                .hasMessageContaining("Missing check output schema");
    }
}