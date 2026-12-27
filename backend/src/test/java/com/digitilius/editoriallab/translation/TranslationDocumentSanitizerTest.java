// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.document.DocumentProcessor;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class TranslationDocumentSanitizerTest {

    private ObjectMapper objectMapper;
    private TranslationDocumentSanitizer sanitizer;
    private DocumentProcessor processor;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        sanitizer = new TranslationDocumentSanitizer(objectMapper);
        processor = new DocumentProcessor(objectMapper);
    }

    @Test
    void setsDocRootAndSchemaVersion() throws Exception {
        JsonNode node = objectMapper.readTree("{\"type\":\"doc\",\"content\":[]}");
        JsonNode sanitized = sanitizer.sanitize(node);

        assertThat(sanitized.path("type").asString()).isEqualTo("doc");
        assertThat(sanitized.path("attrs").path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(sanitized.path("attrs").has("extra")).isFalse();
    }

    @Test
    void dropsInvalidLinkMarksAndSecretAttrs() throws Exception {
        JsonNode node = objectMapper.readTree(
                """
                {"type":"doc","content":[{"type":"paragraph","content":[
                  {"type":"text","text":"Hi","marks":[
                    {"type":"link","attrs":{"href":"javascript:alert(1)","evil":"x"}},
                    {"type":"bold","attrs":{"foo":"bar"}},
                    {"type":"link","attrs":{"href":"https://example.com","title":"Ex"}}
                  ]}
                ]}]}
                """);
        JsonNode sanitized = sanitizer.sanitize(node);
        JsonNode marks = sanitized.path("content").get(0).path("content").get(0).path("marks");
        assertThat(marks).hasSize(2);
        assertThat(marks.get(0).path("type").asString()).isEqualTo("bold");
        assertThat(marks.get(0).has("attrs")).isFalse();
        assertThat(marks.get(1).path("attrs").path("href").asString()).isEqualTo("https://example.com");
    }

    @Test
    void clampsHeadingLevelAndStripsEmptyText() throws Exception {
        JsonNode node = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"heading","attrs":{"level":"9","blockId":"b_notvalid000"},"content":[
                    {"type":"text","text":""},
                    {"type":"text","text":"Title"}
                  ]},
                  {"type":"paragraph","content":[{"type":"text","text":""}]}
                ]}
                """);
        JsonNode sanitized = sanitizer.sanitize(node);
        assertThat(sanitized.path("content").get(0).path("attrs").path("level").asInt()).isEqualTo(4);
        assertThat(sanitized.path("content").get(0).path("content")).hasSize(1);
    }

    @Test
    void wrapsBareInlineAndListItemAtDocLevel() throws Exception {
        JsonNode node = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"text","text":"Loose"},
                  {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"Item"}]}]}
                ]}
                """);
        JsonNode sanitized = sanitizer.sanitize(node);
        assertThat(sanitized.path("content").get(0).path("type").asString()).isEqualTo("paragraph");
        assertThat(sanitized.path("content").get(1).path("type").asString()).isEqualTo("bulletList");
    }

    @Test
    void codeBlockStripsMarksFromText() throws Exception {
        JsonNode node = objectMapper.readTree(
                """
                {"type":"doc","content":[{"type":"codeBlock","content":[
                  {"type":"text","text":"x=1","marks":[{"type":"bold"}]}
                ]}]}
                """);
        JsonNode sanitized = sanitizer.sanitize(node);
        assertThat(sanitized.path("content").get(0).path("content").get(0).has("marks")).isFalse();
    }

    @Test
    void normalizeSucceedsForMalformedFixtures() throws Exception {
        List<String> fixtures = List.of(
                """
                {"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"OK"}],"attrs":{"blockId":"b_extraattr0","noise":1}}],"attrs":{"schemaVersion":2,"noise":true}}
                """,
                """
                {"type":"article","content":[{"type":"heading","attrs":{"level":0},"content":[{"type":"text","text":"H"}]}]}
                """,
                """
                {"type":"doc","content":[{"type":"unknownBlock","content":[{"type":"text","text":"x"}]}]}
                """,
                """
                {"type":"doc","content":[{"type":"blockquote","content":[{"type":"heading","attrs":{"level":3},"content":[{"type":"text","text":"Q"}]}]}]}
                """,
                """
                {"type":"doc","content":[]}
                """);
        for (String fixture : fixtures) {
            JsonNode raw = objectMapper.readTree(fixture);
            assertThatCode(() -> processor.normalize(sanitizer.sanitize(raw))).doesNotThrowAnyException();
        }
    }
}