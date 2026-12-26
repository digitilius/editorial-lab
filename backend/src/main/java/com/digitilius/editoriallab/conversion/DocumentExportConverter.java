// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Function;

/**
 * Exports documents of {@code document-schema.md} to markdown (GitHub-flavoured) and docx through the
 * Pandoc AST (step 1.6). Block ids never reach the output.
 */
@Component("editlab_DocumentExportConverter")
public class DocumentExportConverter {

    private final PandocRunner pandocRunner;
    private final ObjectMapper objectMapper;

    public DocumentExportConverter(PandocRunner pandocRunner, ObjectMapper objectMapper) {
        this.pandocRunner = pandocRunner;
        this.objectMapper = objectMapper;
    }

    /**
     * Writes markdown. Figures become {@code ![alt](target)} plus an italic caption line.
     *
     * @param imageTarget maps a {@code mediaId} to the path written into the markdown (for example
     *                    {@code media/<id>.png}); {@code null} drops the image
     */
    public String toMarkdown(JsonNode document, Function<UUID, String> imageTarget) {
        JsonNode ast = new DocumentAstWriter(objectMapper, DocumentAstWriter.Target.MARKDOWN, imageTarget)
                .write(document);
        return pandocRunner.astToMarkdown(ast.toString());
    }

    /** Converts a document to HTML5 through the Pandoc AST (sandboxed). */
    public String toHtml(JsonNode document, Function<UUID, String> imageTarget) {
        JsonNode ast = new DocumentAstWriter(objectMapper, DocumentAstWriter.Target.MARKDOWN, imageTarget)
                .write(document);
        return pandocRunner.astToHtml(ast.toString());
    }

    /**
     * Writes a docx file. Image targets must be relative paths of files inside {@code resourceDir}.
     *
     * @param imageTarget maps a {@code mediaId} to a path relative to {@code resourceDir}; {@code null}
     *                    drops the image
     */
    public void toDocx(JsonNode document, Function<UUID, String> imageTarget, Path resourceDir, Path output) {
        JsonNode ast = new DocumentAstWriter(objectMapper, DocumentAstWriter.Target.DOCX, imageTarget)
                .write(document);
        pandocRunner.astToDocx(ast.toString(), resourceDir, output);
    }
}
