// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.document.DocumentContract;
import com.digitilius.editoriallab.document.DocumentValidationDetail;
import com.digitilius.editoriallab.document.DocumentValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Component("editlab_TranslationDocumentSanitizer")
public class TranslationDocumentSanitizer {

    private static final int CONCISE_REASON_MAX = 200;
    private static final Pattern LINK_HREF = Pattern.compile("^(https?:|mailto:)", Pattern.CASE_INSENSITIVE);

    private static final Set<String> VALID_MARK_TYPES =
            Set.of("bold", "italic", "code", "link", "strike", "subscript", "superscript");

    private static final Set<String> TOP_LEVEL_BLOCKS = Set.of(
            "paragraph",
            "heading",
            "bulletList",
            "orderedList",
            "blockquote",
            "codeBlock",
            "horizontalRule",
            "footnotes");

    private final ObjectMapper objectMapper;

    public TranslationDocumentSanitizer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ObjectNode sanitize(JsonNode documentNode) {
        ObjectNode doc = objectMapper.createObjectNode();
        doc.put("type", "doc");
        ObjectNode attrs = objectMapper.createObjectNode();
        attrs.put("schemaVersion", DocumentContract.SCHEMA_VERSION);
        doc.set("attrs", attrs);

        ArrayNode content = objectMapper.createArrayNode();
        if (documentNode != null && documentNode.isObject()) {
            JsonNode sourceContent = documentNode.get("content");
            if (sourceContent != null && sourceContent.isArray()) {
                for (JsonNode child : sourceContent) {
                    addTopLevelChild(content, child);
                }
            }
        }
        if (content.isEmpty()) {
            content.add(objectMapper.createObjectNode().put("type", "paragraph"));
        }
        doc.set("content", content);
        return doc;
    }

    public static void logNormalizationFailure(Logger log, DocumentValidationException exception) {
        for (DocumentValidationDetail detail : exception.getDetails()) {
            String pointer = detail.pointer() == null ? "" : detail.pointer();
            log.warn(
                    "event=translationDocumentValidation pointer={} message={}",
                    pointer,
                    detail.message());
        }
        if (exception.getDetails().isEmpty()) {
            log.warn("event=translationDocumentValidation message={}", exception.getMessage());
        }
    }

    public static String conciseReason(DocumentValidationException exception) {
        StringBuilder text = new StringBuilder();
        for (DocumentValidationDetail detail : exception.getDetails()) {
            if (!text.isEmpty()) {
                text.append("; ");
            }
            if (detail.pointer() != null && !detail.pointer().isBlank()) {
                text.append(detail.pointer()).append(": ");
            }
            text.append(detail.message());
            if (text.length() >= CONCISE_REASON_MAX) {
                break;
            }
        }
        if (text.isEmpty()) {
            text.append(exception.getMessage() == null ? "validation failed" : exception.getMessage());
        }
        return truncateConcise(text.toString().replaceAll("\\s+", " ").strip());
    }

    private static String truncateConcise(String text) {
        if (text.length() <= CONCISE_REASON_MAX) {
            return text;
        }
        return text.substring(0, CONCISE_REASON_MAX - 1) + "…";
    }

    private void addTopLevelChild(ArrayNode target, JsonNode node) {
        if (node == null || !node.isObject()) {
            return;
        }
        String type = typeName(node);
        if (type == null) {
            return;
        }
        if (isInlineType(type)) {
            ObjectNode paragraph = wrapInlineNodes(List.of(node));
            if (paragraph != null) {
                target.add(paragraph);
            }
            return;
        }
        if ("listItem".equals(type)) {
            ObjectNode list = sanitizeBulletList(wrapSingleListItem(node));
            if (list != null) {
                target.add(list);
            }
            return;
        }
        if (!TOP_LEVEL_BLOCKS.contains(type)) {
            return;
        }
        JsonNode sanitized = sanitizeBlock(node, false);
        if (sanitized != null) {
            target.add(sanitized);
        }
    }

    private JsonNode sanitizeBlock(JsonNode node, boolean insideCodeBlock) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String type = typeName(node);
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "paragraph", "heading" -> sanitizeParagraphOrHeading(node, type, insideCodeBlock);
            case "bulletList" -> sanitizeBulletList(node);
            case "orderedList" -> sanitizeOrderedList(node);
            case "listItem" -> sanitizeListItem(node);
            case "blockquote" -> sanitizeBlockquote(node);
            case "codeBlock" -> sanitizeCodeBlock(node);
            case "horizontalRule", "footnotes" -> sanitizeSimpleBlock(node, type);
            default -> null;
        };
    }

    private ObjectNode sanitizeParagraphOrHeading(JsonNode node, String type, boolean insideCodeBlock) {
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", type);
        out.set("attrs", type.equals("heading") ? headingAttrs(node.get("attrs")) : blockIdOnlyAttrs(node.get("attrs")));
        ArrayNode inlines = sanitizeInlineContent(node.get("content"), insideCodeBlock);
        if (inlines != null) {
            out.set("content", inlines);
        }
        return out;
    }

    private ObjectNode sanitizeCodeBlock(JsonNode node) {
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "codeBlock");
        out.set("attrs", codeBlockAttrs(node.get("attrs")));
        ArrayNode textNodes = objectMapper.createArrayNode();
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                JsonNode sanitized = sanitizeTextNode(child, true);
                if (sanitized != null) {
                    textNodes.add(sanitized);
                }
            }
        }
        if (!textNodes.isEmpty()) {
            out.set("content", textNodes);
        }
        return out;
    }

    private ObjectNode sanitizeSimpleBlock(JsonNode node, String type) {
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", type);
        out.set("attrs", blockIdOnlyAttrs(node.get("attrs")));
        if ("footnotes".equals(type)) {
            ArrayNode paragraphs = objectMapper.createArrayNode();
            JsonNode content = node.get("content");
            if (content != null && content.isArray()) {
                for (JsonNode child : content) {
                    JsonNode paragraph = sanitizeBlock(child, false);
                    if (paragraph != null && "paragraph".equals(typeName(paragraph))) {
                        paragraphs.add(paragraph);
                    } else if (child != null && isInlineOrText(child)) {
                        ObjectNode wrapped = wrapInlineNodes(List.of(child));
                        if (wrapped != null) {
                            paragraphs.add(wrapped);
                        }
                    }
                }
            }
            if (!paragraphs.isEmpty()) {
                out.set("content", paragraphs);
            } else {
                return null;
            }
        }
        return out;
    }

    private ObjectNode sanitizeBulletList(JsonNode node) {
        ArrayNode items = sanitizeListItems(node.get("content"));
        if (items.isEmpty()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "bulletList");
        out.set("attrs", blockIdOnlyAttrs(node.get("attrs")));
        out.set("content", items);
        return out;
    }

    private ObjectNode sanitizeOrderedList(JsonNode node) {
        ArrayNode items = sanitizeListItems(node.get("content"));
        if (items.isEmpty()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "orderedList");
        out.set("attrs", orderedListAttrs(node.get("attrs")));
        out.set("content", items);
        return out;
    }

    private ArrayNode sanitizeListItems(JsonNode content) {
        ArrayNode items = objectMapper.createArrayNode();
        if (content == null || !content.isArray()) {
            return items;
        }
        for (JsonNode child : content) {
            if (child != null && child.isObject()) {
                String type = typeName(child);
                if ("listItem".equals(type)) {
                    JsonNode item = sanitizeListItem(child);
                    if (item != null) {
                        items.add(item);
                    }
                } else if ("paragraph".equals(type)) {
                    ObjectNode wrapped = wrapParagraphInListItem(child);
                    if (wrapped != null) {
                        items.add(wrapped);
                    }
                }
            }
        }
        return items;
    }

    private ObjectNode sanitizeListItem(JsonNode node) {
        ArrayNode children = objectMapper.createArrayNode();
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                if (child == null || !child.isObject()) {
                    continue;
                }
                String type = typeName(child);
                if ("paragraph".equals(type) || "bulletList".equals(type) || "orderedList".equals(type)) {
                    JsonNode sanitized = sanitizeBlock(child, false);
                    if (sanitized != null) {
                        children.add(sanitized);
                    }
                } else if ("heading".equals(type) || isInlineType(type)) {
                    ObjectNode paragraph = "heading".equals(type)
                            ? (ObjectNode) sanitizeBlock(wrapHeadingAsParagraphSource(child), false)
                            : wrapInlineNodes(List.of(child));
                    if (paragraph != null) {
                        children.add(paragraph);
                    }
                } else if (isInlineOrText(child)) {
                    ObjectNode paragraph = wrapInlineNodes(List.of(child));
                    if (paragraph != null) {
                        children.add(paragraph);
                    }
                }
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "listItem");
        out.set("attrs", blockIdOnlyAttrs(node.get("attrs")));
        out.set("content", children);
        return out;
    }

    private JsonNode wrapHeadingAsParagraphSource(JsonNode heading) {
        ObjectNode paragraph = objectMapper.createObjectNode();
        paragraph.put("type", "paragraph");
        paragraph.set("attrs", blockIdOnlyAttrs(heading.get("attrs")));
        paragraph.set("content", heading.get("content"));
        return paragraph;
    }

    private ObjectNode sanitizeBlockquote(JsonNode node) {
        ArrayNode children = objectMapper.createArrayNode();
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                if (child == null || !child.isObject()) {
                    continue;
                }
                String type = typeName(child);
                if ("paragraph".equals(type) || "bulletList".equals(type) || "orderedList".equals(type)) {
                    JsonNode sanitized = sanitizeBlock(child, false);
                    if (sanitized != null) {
                        children.add(sanitized);
                    }
                } else if ("heading".equals(type) || isInlineType(type)) {
                    ObjectNode paragraph = "heading".equals(type)
                            ? (ObjectNode) sanitizeBlock(wrapHeadingAsParagraphSource(child), false)
                            : wrapInlineNodes(List.of(child));
                    if (paragraph != null) {
                        children.add(paragraph);
                    }
                }
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "blockquote");
        out.set("attrs", blockIdOnlyAttrs(node.get("attrs")));
        out.set("content", children);
        return out;
    }

    private ObjectNode wrapSingleListItem(JsonNode listItem) {
        ObjectNode list = objectMapper.createObjectNode();
        list.put("type", "bulletList");
        ArrayNode content = objectMapper.createArrayNode();
        content.add(listItem);
        list.set("content", content);
        return list;
    }

    private ObjectNode wrapParagraphInListItem(JsonNode paragraph) {
        ObjectNode listItem = objectMapper.createObjectNode();
        listItem.put("type", "listItem");
        listItem.set("attrs", objectMapper.createObjectNode());
        ArrayNode content = objectMapper.createArrayNode();
        JsonNode sanitized = sanitizeBlock(paragraph, false);
        if (sanitized != null) {
            content.add(sanitized);
        }
        if (content.isEmpty()) {
            return null;
        }
        listItem.set("content", content);
        return listItem;
    }

    private ObjectNode wrapInlineNodes(List<JsonNode> nodes) {
        ArrayNode inlines = objectMapper.createArrayNode();
        for (JsonNode node : nodes) {
            if (node == null) {
                continue;
            }
            if (node.isObject()) {
                String type = typeName(node);
                if ("text".equals(type) || "hardBreak".equals(type)) {
                    JsonNode sanitized = "text".equals(type) ? sanitizeTextNode(node, false) : sanitizeHardBreak(node);
                    if (sanitized != null) {
                        inlines.add(sanitized);
                    }
                }
            }
        }
        if (inlines.isEmpty()) {
            return null;
        }
        ObjectNode paragraph = objectMapper.createObjectNode();
        paragraph.put("type", "paragraph");
        paragraph.set("attrs", objectMapper.createObjectNode());
        paragraph.set("content", inlines);
        return paragraph;
    }

    private ArrayNode sanitizeInlineContent(JsonNode content, boolean insideCodeBlock) {
        if (content == null || !content.isArray()) {
            return null;
        }
        ArrayNode inlines = objectMapper.createArrayNode();
        for (JsonNode child : content) {
            if (child == null || !child.isObject()) {
                continue;
            }
            String type = typeName(child);
            if ("text".equals(type)) {
                JsonNode text = sanitizeTextNode(child, insideCodeBlock);
                if (text != null) {
                    inlines.add(text);
                }
            } else if ("hardBreak".equals(type)) {
                inlines.add(sanitizeHardBreak(child));
            }
        }
        return inlines.isEmpty() ? null : inlines;
    }

    private JsonNode sanitizeTextNode(JsonNode node, boolean insideCodeBlock) {
        JsonNode textNode = node.get("text");
        if (textNode == null || textNode.isNull() || textNode.asString("").isEmpty()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "text");
        out.put("text", textNode.asString());
        if (!insideCodeBlock) {
            ArrayNode marks = sanitizeMarks(node.get("marks"));
            if (marks != null && !marks.isEmpty()) {
                out.set("marks", marks);
            }
        }
        return out;
    }

    private ObjectNode sanitizeHardBreak(JsonNode node) {
        ObjectNode out = objectMapper.createObjectNode();
        out.put("type", "hardBreak");
        return out;
    }

    private ArrayNode sanitizeMarks(JsonNode marks) {
        if (marks == null || !marks.isArray()) {
            return null;
        }
        ArrayNode kept = objectMapper.createArrayNode();
        for (JsonNode mark : marks) {
            if (mark == null || !mark.isObject()) {
                continue;
            }
            JsonNode typeNode = mark.get("type");
            if (typeNode == null || !typeNode.isString()) {
                continue;
            }
            String markType = typeNode.asString();
            if (!VALID_MARK_TYPES.contains(markType)) {
                continue;
            }
            ObjectNode clean = objectMapper.createObjectNode();
            clean.put("type", markType);
            if ("link".equals(markType)) {
                ObjectNode linkAttrs = sanitizeLinkAttrs(mark.get("attrs"));
                if (linkAttrs == null) {
                    continue;
                }
                clean.set("attrs", linkAttrs);
            }
            kept.add(clean);
        }
        return kept.isEmpty() ? null : kept;
    }

    private ObjectNode sanitizeLinkAttrs(JsonNode attrs) {
        if (attrs == null || !attrs.isObject()) {
            return null;
        }
        JsonNode hrefNode = attrs.get("href");
        if (hrefNode == null || !hrefNode.isString()) {
            return null;
        }
        String href = hrefNode.asString();
        if (!LINK_HREF.matcher(href).lookingAt()) {
            return null;
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("href", href);
        JsonNode title = attrs.get("title");
        if (title != null && (title.isNull() || title.isString())) {
            out.set("title", title.isNull() ? objectMapper.nullNode() : objectMapper.getNodeFactory().textNode(title.asString()));
        }
        return out;
    }

    private ObjectNode blockIdOnlyAttrs(JsonNode attrs) {
        ObjectNode out = objectMapper.createObjectNode();
        if (attrs != null && attrs.isObject()) {
            JsonNode blockId = attrs.get("blockId");
            if (blockId != null && blockId.isString()) {
                out.put("blockId", blockId.asString());
            }
        }
        return out;
    }

    private ObjectNode headingAttrs(JsonNode attrs) {
        ObjectNode out = blockIdOnlyAttrs(attrs);
        int level = 2;
        if (attrs != null && attrs.isObject()) {
            JsonNode levelNode = attrs.get("level");
            if (levelNode != null) {
                if (levelNode.isInt()) {
                    level = levelNode.intValue();
                } else if (levelNode.isString()) {
                    try {
                        level = Integer.parseInt(levelNode.asString().strip());
                    } catch (NumberFormatException ignored) {
                        level = 2;
                    }
                }
            }
        }
        if (level < 1) {
            level = 1;
        } else if (level > 4) {
            level = 4;
        }
        out.put("level", level);
        return out;
    }

    private ObjectNode orderedListAttrs(JsonNode attrs) {
        ObjectNode out = blockIdOnlyAttrs(attrs);
        if (attrs != null && attrs.isObject()) {
            JsonNode startNode = attrs.get("start");
            if (startNode != null && startNode.isInt() && startNode.intValue() >= 0) {
                out.put("start", startNode.intValue());
            }
        }
        return out;
    }

    private ObjectNode codeBlockAttrs(JsonNode attrs) {
        ObjectNode out = blockIdOnlyAttrs(attrs);
        if (attrs != null && attrs.isObject()) {
            JsonNode language = attrs.get("language");
            if (language != null && (language.isNull() || language.isString())) {
                out.set(
                        "language",
                        language.isNull()
                                ? objectMapper.nullNode()
                                : objectMapper.getNodeFactory().textNode(language.asString()));
            }
        }
        return out;
    }

    private static String typeName(JsonNode node) {
        JsonNode type = node.get("type");
        return type != null && type.isString() ? type.asString() : null;
    }

    private static boolean isInlineType(String type) {
        return "text".equals(type) || "hardBreak".equals(type);
    }

    private static boolean isInlineOrText(JsonNode node) {
        if (!node.isObject()) {
            return false;
        }
        String type = typeName(node);
        return type != null && isInlineType(type);
    }
}