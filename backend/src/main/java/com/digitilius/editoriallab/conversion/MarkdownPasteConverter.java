// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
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
        JsonNode document = importConverter.fromMarkdown(markdown).document().document().deepCopy();
        dropImages((ObjectNode) document);
        return document.toString();
    }

    private void dropImages(ObjectNode node) {
        if (!(node.get("content") instanceof ArrayNode content)) {
            return;
        }
        ArrayNode result = objectMapper.createArrayNode();
        for (JsonNode child : content) {
            if ("figure".equals(child.path("type").asString(""))) {
                for (JsonNode part : child.path("content")) {
                    if ("figcaption".equals(part.path("type").asString("")) && !part.path("content").isEmpty()) {
                        ObjectNode paragraph = objectMapper.createObjectNode();
                        paragraph.put("type", "paragraph");
                        if (part.has("attrs")) {
                            paragraph.set("attrs", part.get("attrs").deepCopy());
                        }
                        paragraph.set("content", part.get("content").deepCopy());
                        result.add(paragraph);
                    }
                }
            } else {
                if (child instanceof ObjectNode object) {
                    dropImages(object);
                }
                result.add(child);
            }
        }
        node.set("content", result);
    }
}
