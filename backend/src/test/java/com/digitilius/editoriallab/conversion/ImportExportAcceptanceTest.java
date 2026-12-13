// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.digitilius.editoriallab.document.DocumentProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step 1.6 acceptance criteria on a synthetic docx fixture ({@code fixtures/report.docx}, see its README):
 * import keeps the structure, and the markdown export re-imports to the same document up to ids.
 */
class ImportExportAcceptanceTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final PandocRunner runner = new PandocRunner(new PandocProperties(), objectMapper);
    private final DocumentProcessor processor = new DocumentProcessor(objectMapper);
    private final DocumentImportConverter importer = new DocumentImportConverter(runner, processor, objectMapper);
    private final DocumentExportConverter exporter =
            new DocumentExportConverter(runner, objectMapper);

    @TempDir
    Path tempDir;

    @Test
    void fixtureDocxKeepsItsStructureOnImport() throws IOException {
        ImportedDocument imported = importFixture();

        JsonNode content = imported.document().document().get("content");
        assertThat(types(content)).containsExactly(
                "heading", "paragraph", "heading", "bulletList", "orderedList", "heading", "table",
                "figure", "figure", "blockquote", "codeBlock", "paragraph", "paragraph", "footnotes");

        assertThat(content.get(0).get("attrs").get("level").asInt()).isEqualTo(1);
        assertThat(content.get(0).get("content").get(0).get("text").asString()).startsWith("Отчёт");
        assertThat(content.get(2).get("attrs").get("level").asInt()).isEqualTo(2);
        assertThat(content.get(5).get("attrs").get("level").asInt()).isEqualTo(3);
        assertThat(imported.document().json()).contains("\"bold\"", "\"italic\"", "\"code\"", "https://example.org/");

        JsonNode bullets = content.get(3);
        assertThat(bullets.get("content")).hasSize(2);
        assertThat(types(bullets.get("content").get(1).get("content"))).containsExactly("paragraph", "orderedList");
        assertThat(content.get(4).get("content")).hasSize(2);

        JsonNode table = content.get(6);
        assertThat(table.get("content")).hasSize(3);
        assertThat(types(table.get("content").get(0).get("content"))).containsOnly("tableHeader");
        assertThat(types(table.get("content").get(1).get("content"))).containsOnly("tableCell");

        assertThat(caption(content.get(7))).isEqualTo("Схема кластера");
        assertThat(caption(content.get(8))).startsWith("Рис. 2.");
        assertThat(text(content.get(10))).isEqualTo("int x = 1;");
        assertThat(text(content.get(11))).isEqualTo("Врезка в собственном стиле Word.");
        assertThat(text(content.get(12))).startsWith("Текст со сноской.[1]");
        assertThat(text(content.get(13).get("content").get(0))).contains("[1]", "Текст сноски.");

        assertThat(imported.images()).hasSize(2);
        for (StagedImage image : imported.images()) {
            assertThat(Files.size(tempDir.resolve("work").resolve(image.source()))).isGreaterThan(100);
        }
        assertThat(imported.warnings()).containsExactly(ImportWarnings.FOOTNOTES);
    }

    @Test
    void markdownExportOfTheImportedFixtureReimportsToTheSameDocument() throws IOException {
        ImportedDocument imported = importFixture();
        JsonNode original = imported.document().document();

        Map<UUID, String> targets = new java.util.HashMap<>();
        imported.images().forEach(image -> targets.put(image.mediaId(), "media/" + image.mediaId() + ".png"));
        String markdown = exporter.toMarkdown(original, targets::get);
        assertThat(markdown).contains("![Схема кластера](media/", "*Рис. 2. Вторая схема без стиля подписи*", "[^1]")
                .doesNotContain("b_");

        JsonNode again = importer.fromMarkdown(markdown).document().document();

        assertThat(withoutIds(again)).isEqualTo(withoutIds(original));
    }

    @Test
    void docxExportOfTheImportedFixtureReimportsToTheSameStructure() throws IOException {
        ImportedDocument imported = importFixture();
        Path resources = Files.createDirectories(tempDir.resolve("export/media"));
        Map<UUID, String> targets = new java.util.HashMap<>();
        for (StagedImage image : imported.images()) {
            String target = "media/" + image.mediaId() + ".png";
            Files.copy(tempDir.resolve("work").resolve(image.source()), tempDir.resolve("export").resolve(target));
            targets.put(image.mediaId(), target);
        }
        Path output = tempDir.resolve("export/out.docx");
        exporter.toDocx(imported.document().document(), targets::get, tempDir.resolve("export"), output);

        Path work = Files.createDirectory(tempDir.resolve("work2"));
        ImportedDocument again = importer.fromDocx(output, work);

        assertThat(types(again.document().document().get("content")))
                .isEqualTo(types(imported.document().document().get("content")));
        assertThat(again.images()).hasSize(2);
    }

    private ImportedDocument importFixture() throws IOException {
        Path docx = tempDir.resolve("report.docx");
        try (InputStream in = getClass().getResourceAsStream("/fixtures/report.docx")) {
            Files.copy(in, docx);
        }
        Path work = Files.createDirectory(tempDir.resolve("work"));
        return importer.fromDocx(docx, work);
    }

    private static List<String> types(JsonNode nodes) {
        List<String> types = new ArrayList<>();
        nodes.forEach(node -> types.add(node.get("type").asString()));
        return types;
    }

    private static String text(JsonNode block) {
        StringBuilder text = new StringBuilder();
        block.path("content").forEach(node -> text.append(node.path("text").asString("")));
        return text.toString();
    }

    private static String caption(JsonNode figure) {
        for (JsonNode part : figure.get("content")) {
            if ("figcaption".equals(part.get("type").asString())) {
                return text(part);
            }
        }
        return "";
    }

    /** The document without {@code blockId} and {@code mediaId}, which differ between imports by design. */
    private JsonNode withoutIds(JsonNode node) {
        JsonNode copy = node.deepCopy();
        strip(copy);
        return copy;
    }

    private void strip(JsonNode node) {
        if (node instanceof ObjectNode object) {
            JsonNode attrs = object.get("attrs");
            if (attrs instanceof ObjectNode attrsObject) {
                attrsObject.remove("blockId");
                attrsObject.remove("mediaId");
            }
            object.forEach(this::strip);
        } else if (node instanceof ArrayNode array) {
            array.forEach(this::strip);
        }
    }
}
