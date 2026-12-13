// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.DocumentProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pandoc AST to document mapping ({@code document-schema.md}, "Импорт и экспорт"). Inputs are synthetic;
 * every result passes {@link DocumentProcessor} (block ids and the document schema).
 */
class DocumentImportConverterTest {

    private static final byte[] ONE_PIXEL_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final PandocRunner runner = new PandocRunner(new PandocProperties(), objectMapper);
    private final DocumentImportConverter converter =
            new DocumentImportConverter(runner, new DocumentProcessor(objectMapper), objectMapper);

    @TempDir
    Path tempDir;

    @Test
    void mapsHeadingsParagraphsAndMarks() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                # One

                ###### Six

                Plain **bold** *italic* `code` ~~strike~~ H~2~O x^2^ [site](https://example.org "Title")\\
                next line and [internal](#anchor).
                """));

        JsonNode content = content(result);
        assertThat(types(content)).containsExactly("heading", "heading", "paragraph");
        assertThat(content.get(0).get("attrs").get("level").asInt()).isEqualTo(1);
        assertThat(content.get(1).get("attrs").get("level").asInt()).isEqualTo(4);
        JsonNode inline = content.get(2).get("content");
        assertThat(markedText(inline, "bold")).isEqualTo("bold");
        assertThat(markedText(inline, "italic")).isEqualTo("italic");
        assertThat(markedText(inline, "code")).isEqualTo("code");
        assertThat(markedText(inline, "strike")).isEqualTo("strike");
        assertThat(markedText(inline, "subscript")).isEqualTo("2");
        assertThat(markedText(inline, "superscript")).isEqualTo("2");
        assertThat(markedText(inline, "link")).isEqualTo("site");
        assertThat(inline.toString()).contains("\"href\":\"https://example.org\"", "\"title\":\"Title\"",
                "\"type\":\"hardBreak\"", "and internal.");
        assertThat(result.warnings()).isEmpty();
        assertThat(result.document().plainText()).startsWith("One\n\nSix\n\nPlain bold");
    }

    @Test
    void mapsNestedListsAndOrderedStart() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                3. three
                4. four
                    - nested a
                    - nested b

                - bullet
                """));

        JsonNode content = content(result);
        assertThat(types(content)).containsExactly("orderedList", "bulletList");
        assertThat(content.get(0).get("attrs").get("start").asInt()).isEqualTo(3);
        JsonNode second = content.get(0).get("content").get(1);
        assertThat(types(second.get("content"))).containsExactly("paragraph", "bulletList");
        assertThat(second.get("content").get(1).get("content")).hasSize(2);
    }

    @Test
    void mapsTablesWithMergedCellsAndSimplifiesCells() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("html", """
                <table>
                  <thead><tr><th>Name</th><th>Value</th></tr></thead>
                  <tbody>
                    <tr><td rowspan="2">Merged rows</td><td>1</td></tr>
                    <tr><td><ul><li>item one</li><li>item two</li></ul></td></tr>
                    <tr><td colspan="2">Merged columns</td></tr>
                  </tbody>
                </table>
                """));

        JsonNode table = content(result).get(0);
        assertThat(table.get("type").asString()).isEqualTo("table");
        JsonNode rows = table.get("content");
        assertThat(rows).hasSize(4);
        assertThat(types(rows.get(0).get("content"))).containsExactly("tableHeader", "tableHeader");
        assertThat(rows.get(1).get("content").get(0).get("attrs").get("rowspan").asInt()).isEqualTo(2);
        assertThat(rows.get(3).get("content").get(0).get("attrs").get("colspan").asInt()).isEqualTo(2);
        JsonNode listCell = rows.get(2).get("content").get(0);
        assertThat(types(listCell.get("content"))).containsExactly("paragraph", "paragraph");
        assertThat(result.warnings()).contains(ImportWarnings.CELL_SIMPLIFIED);
    }

    @Test
    void mapsFiguresAndAttachesRisCaptions() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                ![Cluster diagram](media/a.png)

                ![](media/b.png)

                Рис. 2. Схема процесса

                Text with an inline image ![x](media/c.png) inside.
                """));

        JsonNode content = content(result);
        assertThat(types(content)).containsExactly("figure", "figure", "paragraph", "figure", "paragraph");
        JsonNode first = content.get(0);
        assertThat(first.get("content").get(0).get("attrs").get("alt").asString()).isEqualTo("Cluster diagram");
        assertThat(first.get("content").get(1).get("type").asString()).isEqualTo("figcaption");
        JsonNode second = content.get(1);
        assertThat(second.get("content").get(1).get("content").get(0).get("text").asString())
                .isEqualTo("Рис. 2. Схема процесса");
        assertThat(result.images()).extracting(StagedImage::source)
                .containsExactly("media/a.png", "media/b.png", "media/c.png");
        assertThat(first.get("content").get(0).get("attrs").get("mediaId").asString())
                .isEqualTo(result.images().get(0).mediaId().toString());
    }

    @Test
    void movesFootnotesToTheEnd() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                First claim.[^a] Second claim.[^b]

                [^a]: Source one.
                [^b]: Source two.
                """));

        JsonNode content = content(result);
        assertThat(types(content)).containsExactly("paragraph", "footnotes");
        assertThat(content.get(0).get("content").get(0).get("text").asString())
                .isEqualTo("First claim.[1] Second claim.[2]");
        JsonNode notes = content.get(1).get("content");
        assertThat(notes.get(0).get("content").get(0).get("text").asString()).isEqualTo("[1] Source one.");
        assertThat(notes.get(1).get("content").get(0).get("text").asString()).isEqualTo("[2] Source two.");
        assertThat(result.warnings()).contains(ImportWarnings.FOOTNOTES);
    }

    @Test
    void simplifiesQuotesAndKeepsCodeLanguage() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                > ## Quoted heading
                >
                > Quoted text.

                ```java
                int x = 1;
                ```
                """));

        JsonNode content = content(result);
        assertThat(types(content)).containsExactly("blockquote", "codeBlock");
        assertThat(types(content.get(0).get("content"))).containsExactly("paragraph", "paragraph");
        assertThat(content.get(1).get("attrs").get("language").asString()).isEqualTo("java");
        assertThat(content.get(1).get("content").get(0).get("text").asString()).isEqualTo("int x = 1;");
        assertThat(result.warnings()).contains(ImportWarnings.LIST_SIMPLIFIED);
    }

    @Test
    void dropsRawContentTableOfContentsAndUnsupportedLinks() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", """
                [Chapter 1](#_Toc123)

                Text <span>kept</span> and <b>raw</b>, [ftp](ftp://example.org) and $E=mc^2$.

                <div>raw block</div>
                """));

        JsonNode content = content(result);
        assertThat(result.document().plainText()).doesNotContain("Chapter 1").contains("ftp").contains("E=mc^2");
        assertThat(types(content)).doesNotContain("heading");
        assertThat(result.warnings()).contains(ImportWarnings.TABLE_OF_CONTENTS, ImportWarnings.UNSUPPORTED_LINK,
                ImportWarnings.MATH);
        assertThat(String.join("|", result.warnings())).contains(ImportWarnings.RAW_CONTENT);
    }

    @Test
    void emptyInputGivesOneEmptyParagraph() {
        ImportedDocument result = converter.fromAst(PandocTestSupport.ast("markdown", ""));

        assertThat(types(content(result))).containsExactly("paragraph");
    }

    @Test
    void rejectsUnsupportedAstVersion() {
        assertThatThrownBy(() -> converter.fromAst("{\"pandoc-api-version\":[1,22],\"meta\":{},\"blocks\":[]}"))
                .isInstanceOf(PandocException.class);
    }

    @Test
    void importsSyntheticDocxEndToEnd() throws Exception {
        Path exportDir = Files.createDirectory(tempDir.resolve("export"));
        Files.createDirectory(exportDir.resolve("media"));
        Files.write(exportDir.resolve("media/diagram.png"), ONE_PIXEL_PNG);
        String sourceAst = PandocTestSupport.ast("markdown", """
                # Report

                Intro with a note.[^1]

                | Name | Value |
                |------|-------|
                | a    | 1     |

                ![](media/diagram.png)

                Рис. 1. Diagram

                > Quoted text.

                [^1]: The note.
                """);
        Path docx = exportDir.resolve("report.docx");
        runner.astToDocx(sourceAst, exportDir, docx);
        Path workDir = Files.createDirectory(tempDir.resolve("import"));

        ImportedDocument result = converter.fromDocx(docx, workDir);

        JsonNode content = content(result);
        assertThat(types(content))
                .containsExactly("heading", "paragraph", "table", "figure", "blockquote", "footnotes");
        assertThat(content.get(3).get("content")).hasSize(2);
        assertThat(result.images()).hasSize(1);
        assertThat(Files.exists(workDir.resolve(result.images().get(0).source()))).isTrue();
    }

    private static JsonNode content(ImportedDocument result) {
        return result.document().document().get("content");
    }

    private static List<String> types(JsonNode nodes) {
        List<String> types = new ArrayList<>();
        nodes.forEach(n -> types.add(n.get("type").asString()));
        return types;
    }

    private static String markedText(JsonNode inline, String mark) {
        StringBuilder text = new StringBuilder();
        for (JsonNode node : inline) {
            JsonNode marks = node.get("marks");
            if (marks != null) {
                for (JsonNode m : marks) {
                    if (m.get("type").asString().equals(mark)) {
                        text.append(node.get("text").asString());
                    }
                }
            }
        }
        return text.toString();
    }
}
