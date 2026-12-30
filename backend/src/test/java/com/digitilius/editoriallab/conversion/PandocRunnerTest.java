// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the real Pandoc executable (installed in CI and the image; see the README files).
 */
class PandocRunnerTest {

    private static final byte[] ONE_PIXEL_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @TempDir
    Path tempDir;

    @Test
    void reportsVersion() {
        assertThat(runner(new PandocProperties()).version()).startsWith("pandoc 3.");
    }

    @Test
    void markdownRoundTripsThroughAst() {
        PandocRunner runner = runner(new PandocProperties());

        String ast = runner.markdownToAst("# Title\n\nSome *text* with a [link](https://example.org).\n");
        assertThat(objectMapper.readTree(ast).get("blocks").get(0).get("t").asString()).isEqualTo("Header");

        String markdown = runner.astToMarkdown(ast);
        assertThat(markdown).contains("# Title").contains("*text*").contains("[link](https://example.org)");
    }

    @Test
    void docxExportAndImportKeepImages() throws Exception {
        PandocRunner runner = runner(new PandocProperties());
        Path exportDir = Files.createDirectory(tempDir.resolve("export"));
        Files.createDirectory(exportDir.resolve("media"));
        Files.write(exportDir.resolve("media/one.png"), ONE_PIXEL_PNG);
        String ast = runner.markdownToAst("# Report\n\n![Diagram](media/one.png)\n\nРис. 1. Diagram\n");
        Path docx = exportDir.resolve("report.docx");

        runner.astToDocx(ast, exportDir, docx);

        Path importDir = Files.createDirectory(tempDir.resolve("import"));
        String imported = runner.docxToAst(docx, importDir);
        assertThat(imported).contains("\"Image\"").contains("./media/");
        try (var files = Files.list(importDir.resolve("media"))) {
            assertThat(files.count()).isEqualTo(1);
        }
    }

    @Test
    void docxExportRejectsUnsafeImageTargets() {
        PandocRunner runner = runner(new PandocProperties());
        for (String target : new String[]{"https://example.org/a.png", "../a.png", "/etc/a.png", "media/../../a.png"}) {
            String ast = runner.markdownToAst("![x](" + target + ")\n");
            assertThatThrownBy(() -> runner.astToDocx(ast, tempDir, tempDir.resolve("out.docx")))
                    .isInstanceOf(PandocException.class)
                    .extracting(e -> ((PandocException) e).getReason())
                    .isEqualTo(PandocException.Reason.INVALID_INPUT);
        }
    }

    @Test
    void rejectsOversizedInput() {
        PandocProperties properties = new PandocProperties();
        properties.setMaxInputSize(DataSize.ofBytes(10));

        assertThatThrownBy(() -> runner(properties).markdownToAst("more than ten bytes"))
                .isInstanceOf(PandocException.class)
                .extracting(e -> ((PandocException) e).getReason())
                .isEqualTo(PandocException.Reason.INPUT_TOO_LARGE);
    }

    @Test
    void rejectsOversizedOutput() {
        PandocProperties properties = new PandocProperties();
        properties.setMaxOutputSize(DataSize.ofBytes(100));

        assertThatThrownBy(() -> runner(properties).markdownToAst("word ".repeat(1000)))
                .isInstanceOf(PandocException.class)
                .extracting(e -> ((PandocException) e).getReason())
                .isEqualTo(PandocException.Reason.OUTPUT_TOO_LARGE);
    }

    @Test
    void killsSlowProcess() throws Exception {
        Path script = tempDir.resolve("slow-pandoc.sh");
        Files.writeString(script, "#!/bin/sh\nsleep 10\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        PandocProperties properties = new PandocProperties();
        properties.setExecutable(script.toString());
        properties.setTimeout(Duration.ofMillis(300));

        long started = System.nanoTime();
        assertThatThrownBy(() -> runner(properties).markdownToAst("text"))
                .isInstanceOf(PandocException.class)
                .extracting(e -> ((PandocException) e).getReason())
                .isEqualTo(PandocException.Reason.TIMEOUT);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(8));
    }

    @Test
    void reportsMissingExecutable() {
        PandocProperties properties = new PandocProperties();
        properties.setExecutable(tempDir.resolve("no-such-pandoc").toString());

        assertThatThrownBy(() -> runner(properties).markdownToAst("text"))
                .isInstanceOf(PandocException.class)
                .extracting(e -> ((PandocException) e).getReason())
                .isEqualTo(PandocException.Reason.NOT_AVAILABLE);
    }

    @Test
    void reportsPandocFailure() {
        assertThatThrownBy(() -> runner(new PandocProperties()).astToMarkdown("not an AST"))
                .isInstanceOf(PandocException.class)
                .extracting(e -> ((PandocException) e).getReason())
                .isEqualTo(PandocException.Reason.FAILED);
    }

    @Test
    void htmlExportDoesNotWrapParagraphLines() {
        PandocRunner runner = runner(new PandocProperties());
        String longParagraph = "word ".repeat(40).strip();
        String ast = runner.markdownToAst(longParagraph + "\n");
        String html = runner.astToHtml(ast);
        int start = html.indexOf("<p>");
        int end = html.indexOf("</p>");
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        String inner = html.substring(start + 3, end);
        assertThat(inner).doesNotContain("\n");
    }

    private PandocRunner runner(PandocProperties properties) {
        return new PandocRunner(properties, objectMapper);
    }
}
