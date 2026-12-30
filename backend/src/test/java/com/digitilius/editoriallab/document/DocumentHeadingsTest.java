// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentHeadingsTest {

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    @Test
    void firstHeadingWhenDocumentStartsWithHeading() throws Exception {
        JsonNode doc = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"Заголовок"}]},
                  {"type":"paragraph","content":[{"type":"text","text":"Тело"}]}
                ]}
                """);
        assertThat(DocumentHeadings.firstHeadingPlainText(doc)).isEqualTo("Заголовок");
    }

    @Test
    void emptyWhenFirstBlockIsNotHeading() throws Exception {
        JsonNode doc = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"paragraph","content":[{"type":"text","text":"Вступление"}]},
                  {"type":"heading","attrs":{"level":1},"content":[{"type":"text","text":"Позже"}]}
                ]}
                """);
        assertThat(DocumentHeadings.firstHeadingPlainText(doc)).isEmpty();
    }

    @Test
    void publicationBodyOmitsLeadingTitleHeading() throws Exception {
        JsonNode doc = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"heading","attrs":{"blockId":"b_h1a0000001","level":1},
                   "content":[{"type":"text","text":"Титул"}]},
                  {"type":"paragraph","attrs":{"blockId":"b_p1a0000002"},
                   "content":[{"type":"text","text":"Абзац"}]}
                ]}
                """);
        JsonNode trimmed = DocumentHeadings.documentForPublicationBody(doc, true);
        assertThat(trimmed.get("content")).hasSize(1);
        assertThat(trimmed.get("content").get(0).path("type").asString()).isEqualTo("paragraph");
    }

    @Test
    void publicationBodyKeepsLoneHeadingBlock() throws Exception {
        JsonNode doc = objectMapper.readTree(
                """
                {"type":"doc","content":[
                  {"type":"heading","attrs":{"level":1},"content":[{"type":"text","text":"Только заголовок"}]}
                ]}
                """);
        JsonNode trimmed = DocumentHeadings.documentForPublicationBody(doc, true);
        assertThat(trimmed).isSameAs(doc);
    }
}