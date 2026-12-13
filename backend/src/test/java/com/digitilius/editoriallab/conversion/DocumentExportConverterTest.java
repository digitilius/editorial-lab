// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.DocumentProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Export to markdown and docx; the markdown round trip must give the same document up to block ids
 * (step 1.6 acceptance criterion, documents without images).
 */
class DocumentExportConverterTest {

    private static final byte[] ONE_PIXEL_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private static final String MEDIA_ID = "6f1c2a4e-8b3d-4c5e-9f00-112233445566";

    private static final String RICH_DOCUMENT = """
            {"type":"doc","attrs":{"schemaVersion":1},"content":[
              {"type":"heading","attrs":{"level":1},"content":[{"type":"text","text":"Почему Kafka не очередь"}]},
              {"type":"heading","attrs":{"level":3},"content":[{"type":"text","text":"Details"}]},
              {"type":"paragraph","content":[
                {"type":"text","text":"Plain "},
                {"type":"text","marks":[{"type":"bold"}],"text":"bold"},
                {"type":"text","text":" and "},
                {"type":"text","marks":[{"type":"bold"},{"type":"italic"}],"text":"both"},
                {"type":"text","text":", "},
                {"type":"text","marks":[{"type":"code"}],"text":"snake_case()"},
                {"type":"text","text":", "},
                {"type":"text","marks":[{"type":"strike"}],"text":"old"},
                {"type":"text","text":", H"},
                {"type":"text","marks":[{"type":"subscript"}],"text":"2"},
                {"type":"text","text":"O, x"},
                {"type":"text","marks":[{"type":"superscript"}],"text":"2"},
                {"type":"text","text":" = 2 * 3 #1 "},
                {"type":"text","marks":[{"type":"link","attrs":{"href":"https://kafka.apache.org/","title":"Kafka"}}],"text":"KRaft"},
                {"type":"text","text":" claim[1]."},
                {"type":"hardBreak"},
                {"type":"text","text":"Second line with «кавычки»."}]},
              {"type":"orderedList","attrs":{"start":3},"content":[
                {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"three"}]}]},
                {"type":"listItem","content":[
                  {"type":"paragraph","content":[{"type":"text","text":"four"}]},
                  {"type":"bulletList","content":[
                    {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"nested a"}]}]},
                    {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"nested b"}]}]}]}]}]},
              {"type":"blockquote","content":[
                {"type":"paragraph","content":[{"type":"text","text":"Quoted text."}]},
                {"type":"bulletList","content":[
                  {"type":"listItem","content":[{"type":"paragraph","content":[{"type":"text","text":"quoted item"}]}]}]}]},
              {"type":"codeBlock","attrs":{"language":"java"},"content":[{"type":"text","text":"int x = 1;\\nint y = 2;"}]},
              {"type":"horizontalRule"},
              {"type":"table","content":[
                {"type":"tableRow","content":[
                  {"type":"tableHeader","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"Name"}]}]},
                  {"type":"tableHeader","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"Value"}]}]}]},
                {"type":"tableRow","content":[
                  {"type":"tableCell","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"a"}]}]},
                  {"type":"tableCell","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"1"}]}]}]}]},
              {"type":"table","content":[
                {"type":"tableRow","content":[
                  {"type":"tableHeader","attrs":{"colspan":2,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"Merged header"}]}]}]},
                {"type":"tableRow","content":[
                  {"type":"tableCell","attrs":{"colspan":1,"rowspan":2},"content":[{"type":"paragraph","content":[{"type":"text","text":"Merged rows"}]}]},
                  {"type":"tableCell","attrs":{"colspan":1,"rowspan":1},"content":[
                    {"type":"paragraph","content":[{"type":"text","text":"first"}]},
                    {"type":"paragraph","content":[{"type":"text","text":"second"}]}]}]},
                {"type":"tableRow","content":[
                  {"type":"tableCell","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"x"}]}]}]}]},
              {"type":"footnotes","content":[
                {"type":"paragraph","content":[{"type":"text","text":"[1] Source: "},
                  {"type":"text","marks":[{"type":"italic"}],"text":"Kafka docs"},
                  {"type":"text","text":"."}]}]}
            ]}
            """;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final DocumentProcessor documentProcessor = new DocumentProcessor(objectMapper);
    private final PandocRunner runner = new PandocRunner(new PandocProperties(), objectMapper);
    private final DocumentImportConverter importer = new DocumentImportConverter(runner, documentProcessor, objectMapper);
    private final DocumentExportConverter exporter = new DocumentExportConverter(runner, objectMapper);

    @TempDir
    Path tempDir;

    @Test
    void markdownRoundTripKeepsTheDocument() {
        JsonNode original = documentProcessor.normalize(RICH_DOCUMENT).document();

        String markdown = exporter.toMarkdown(original, id -> null);
        ImportedDocument reimported = importer.fromMarkdown(markdown);

        assertThat(markdown).doesNotContain("b_").contains("[^1]").contains("<table");
        assertThat(reimported.warnings()).containsExactly(ImportWarnings.FOOTNOTES);
        assertThat(withoutBlockIds(reimported.document().document())).isEqualTo(withoutBlockIds(original));
    }

    @Test
    void markdownWritesFiguresAsImageAndItalicCaption() {
        JsonNode document = documentProcessor.normalize(figureDocument()).document();

        String markdown = exporter.toMarkdown(document, id -> "media/" + id + ".png");
        String withoutImages = exporter.toMarkdown(document, id -> null);

        assertThat(markdown).contains("![Схема кластера](media/" + MEDIA_ID + ".png)")
                .contains("*Рис. 1. Кластер на KRaft*");
        assertThat(withoutImages).doesNotContain("![").contains("Рис. 1. Кластер на KRaft");
    }

    @Test
    void docxExportKeepsStructureFiguresAndFootnotes() throws Exception {
        JsonNode document = documentProcessor.normalize(figureDocument()).document();
        Path resources = Files.createDirectory(tempDir.resolve("export"));
        Files.createDirectory(resources.resolve("media"));
        Files.write(resources.resolve("media/" + MEDIA_ID + ".png"), ONE_PIXEL_PNG);
        Path docx = resources.resolve("article.docx");

        exporter.toDocx(document, id -> "media/" + id + ".png", resources, docx);

        Path workDir = Files.createDirectory(tempDir.resolve("import"));
        ImportedDocument reimported = importer.fromDocx(docx, workDir);
        JsonNode content = reimported.document().document().get("content");
        assertThat(types(content)).containsExactly("heading", "paragraph", "figure", "table", "footnotes");
        assertThat(content.get(2).get("content").get(1).get("content").get(0).get("text").asString())
                .isEqualTo("Рис. 1. Кластер на KRaft");
        assertThat(content.get(1).get("content").get(0).get("text").asString()).isEqualTo("Text with a note[1].");
        assertThat(reimported.images()).hasSize(1);
        assertThat(Files.size(workDir.resolve(reimported.images().get(0).source()))).isEqualTo(ONE_PIXEL_PNG.length);
    }

    private static String figureDocument() {
        return """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[
                  {"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"Report"}]},
                  {"type":"paragraph","content":[{"type":"text","text":"Text with a note[1]."}]},
                  {"type":"figure","content":[
                    {"type":"image","attrs":{"mediaId":"%s","alt":"Схема кластера"}},
                    {"type":"figcaption","content":[{"type":"text","text":"Рис. 1. Кластер на KRaft"}]}]},
                  {"type":"table","content":[
                    {"type":"tableRow","content":[
                      {"type":"tableHeader","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"A"}]}]}]},
                    {"type":"tableRow","content":[
                      {"type":"tableCell","attrs":{"colspan":1,"rowspan":1},"content":[{"type":"paragraph","content":[{"type":"text","text":"1"}]}]}]}]},
                  {"type":"footnotes","content":[{"type":"paragraph","content":[{"type":"text","text":"[1] The note."}]}]}
                ]}
                """.formatted(MEDIA_ID);
    }

    private static JsonNode withoutBlockIds(JsonNode node) {
        JsonNode copy = node.deepCopy();
        strip(copy);
        return copy;
    }

    private static void strip(JsonNode node) {
        if (node.isObject()) {
            JsonNode attrs = node.get("attrs");
            if (attrs instanceof ObjectNode objectAttrs) {
                objectAttrs.remove("blockId");
                if (objectAttrs.isEmpty()) {
                    ((ObjectNode) node).remove("attrs");
                }
            }
            node.values().forEach(DocumentExportConverterTest::strip);
        } else if (node.isArray()) {
            node.forEach(DocumentExportConverterTest::strip);
        }
    }

    private static List<String> types(JsonNode nodes) {
        List<String> types = new ArrayList<>();
        nodes.forEach(n -> types.add(n.get("type").asString()));
        return types;
    }
}
