// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;

/**
 * Converts docx files and markdown into documents of {@code document-schema.md} through the Pandoc AST
 * (step 1.6). The result is normalized and validated by {@link DocumentProcessor}.
 */
@Component("editlab_DocumentImportConverter")
public class DocumentImportConverter {

    private final PandocRunner pandocRunner;
    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;

    public DocumentImportConverter(PandocRunner pandocRunner,
                                   DocumentProcessor documentProcessor,
                                   ObjectMapper objectMapper) {
        this.pandocRunner = pandocRunner;
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
    }

    /**
     * Converts a docx file. Images are extracted into {@code workDir}; {@link StagedImage#source()} is
     * relative to it.
     */
    public ImportedDocument fromDocx(Path docx, Path workDir) {
        return fromAst(pandocRunner.docxToAst(docx, workDir));
    }

    /**
     * Converts GitHub-flavoured markdown. HTML tables in it (Pandoc writes tables with merged or
     * multi-paragraph cells that way) are parsed as tables, other raw HTML is dropped with a warning.
     */
    public ImportedDocument fromMarkdown(String markdown) {
        return fromAst(expandHtmlTables(pandocRunner.markdownToAst(markdown)));
    }

    private String expandHtmlTables(String astJson) {
        JsonNode root = readTree(astJson);
        ArrayNode blocks = (ArrayNode) root.get("blocks");
        if (blocks == null) {
            return astJson;
        }
        ArrayNode expanded = objectMapper.createArrayNode();
        boolean changed = false;
        for (JsonNode block : blocks) {
            JsonNode c = block.get("c");
            if ("RawBlock".equals(block.path("t").asString()) && c != null && "html".equals(c.get(0).asString())
                    && c.get(1).asString().contains("<table")) {
                JsonNode html = readTree(pandocRunner.htmlToAst(c.get(1).asString()));
                html.get("blocks").forEach(expanded::add);
                changed = true;
            } else {
                expanded.add(block);
            }
        }
        if (!changed) {
            return astJson;
        }
        ((ObjectNode) root).set("blocks", expanded);
        return root.toString();
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw new PandocException(PandocException.Reason.FAILED, "Pandoc produced invalid JSON", e);
        }
    }

    /** Converts a Pandoc JSON AST. */
    public ImportedDocument fromAst(String astJson) {
        JsonNode root = readTree(astJson);
        PandocAstReader reader = new PandocAstReader(objectMapper);
        JsonNode document = reader.read(root);
        NormalizedDocument normalized = documentProcessor.normalize(document);
        return new ImportedDocument(normalized, reader.warnings(), reader.images());
    }
}
