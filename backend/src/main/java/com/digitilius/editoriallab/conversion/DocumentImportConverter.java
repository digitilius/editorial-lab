// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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

    /** Converts GitHub-flavoured markdown. */
    public ImportedDocument fromMarkdown(String markdown) {
        return fromAst(pandocRunner.markdownToAst(markdown));
    }

    /** Converts a Pandoc JSON AST. */
    public ImportedDocument fromAst(String astJson) {
        JsonNode root;
        try {
            root = objectMapper.readTree(astJson);
        } catch (JacksonException e) {
            throw new PandocException(PandocException.Reason.FAILED, "Pandoc produced invalid JSON", e);
        }
        PandocAstReader reader = new PandocAstReader(objectMapper);
        JsonNode document = reader.read(root);
        NormalizedDocument normalized = documentProcessor.normalize(document);
        return new ImportedDocument(normalized, reader.warnings(), reader.images());
    }
}
