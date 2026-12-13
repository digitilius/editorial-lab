// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts pasted markdown into a document with the same mapping as file import.
 * <p>
 * A paste carries no image files, so images are dropped: a figure with a caption becomes a paragraph with
 * the caption text, a figure without a caption disappears.
 */
@Component("editlab_MarkdownPasteConverter")
public class MarkdownPasteConverter {

    private final DocumentImportConverter importConverter;
    private final ObjectMapper objectMapper;

    public MarkdownPasteConverter(DocumentImportConverter importConverter, ObjectMapper objectMapper) {
        this.importConverter = importConverter;
        this.objectMapper = objectMapper;
    }

    /**
     * Returns the document JSON (not yet stored; the caller normalizes it again).
     *
     * @throws PandocException when Pandoc cannot convert the text
     */
    public String toDocumentJson(String markdown) {
        ObjectNode document = (ObjectNode) importConverter.fromMarkdown(markdown).document().document().deepCopy();
        DocumentImages.drop(document, mediaId -> true, objectMapper);
        return document.toString();
    }
}
