// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.lang.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts a ProseMirror document of {@code document-schema.md} into a Pandoc JSON AST (API 1.23) for
 * export; the reverse of {@link PandocAstReader}. Block ids are not written.
 * <p>
 * Footnotes: the reader keeps a {@code [n]} marker in the text and moves the note to the {@code footnotes}
 * block as a paragraph starting with {@code [n] }. The writer turns such pairs back into real notes, so
 * docx gets Word footnotes and markdown gets {@code [^n]} notes. Paragraphs of the footnotes block that
 * do not follow this pattern are written as plain paragraphs.
 */
final class DocumentAstWriter {

    /** How figures are written. */
    enum Target {
        /** Pandoc {@code Figure} with caption (Word caption style). */
        DOCX,
        /** {@code ![alt](target)} and an italic caption line ({@code document-schema.md}). */
        MARKDOWN
    }

    private static final Pattern NOTE_START = Pattern.compile("^\\[(\\d+)]( |$)");
    private static final Pattern NOTE_MARKER = Pattern.compile("\\[(\\d+)]");
    private static final List<String> WRAP_ORDER =
            List.of("superscript", "subscript", "strike", "link", "italic", "bold");

    private final ObjectMapper objectMapper;
    private final Target target;
    private final Function<UUID, String> imageTarget;
    private final Map<Integer, List<JsonNode>> notes = new HashMap<>();

    /**
     * @param imageTarget maps a {@code mediaId} to the image path written into the AST; {@code null}
     *                    drops the image (its caption stays as a paragraph)
     */
    DocumentAstWriter(ObjectMapper objectMapper, Target target, Function<UUID, String> imageTarget) {
        this.objectMapper = objectMapper;
        this.target = target;
        this.imageTarget = imageTarget;
    }

    ObjectNode write(JsonNode document) {
        JsonNode content = document.get("content");
        List<JsonNode> body = new ArrayList<>();
        List<JsonNode> plainFootnotes = new ArrayList<>();
        if (content != null) {
            for (JsonNode block : content) {
                if ("footnotes".equals(type(block))) {
                    collectNotes(block, plainFootnotes);
                } else {
                    body.add(block);
                }
            }
        }
        ArrayNode blocks = objectMapper.createArrayNode();
        for (JsonNode block : body) {
            block(block, blocks);
        }
        for (JsonNode paragraph : plainFootnotes) {
            block(paragraph, blocks);
        }
        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode version = root.putArray("pandoc-api-version");
        version.add(1).add(23).add(1);
        root.putObject("meta");
        root.set("blocks", blocks);
        return root;
    }

    // ---- Footnotes ----

    private void collectNotes(JsonNode footnotes, List<JsonNode> plain) {
        Integer current = null;
        for (JsonNode paragraph : footnotes.get("content")) {
            String text = firstText(paragraph);
            Matcher matcher = NOTE_START.matcher(text);
            if (matcher.find()) {
                current = Integer.valueOf(matcher.group(1));
                List<JsonNode> blocks = new ArrayList<>();
                JsonNode stripped = stripPrefix(paragraph, matcher.end());
                if (stripped.has("content") && !stripped.get("content").isEmpty()) {
                    blocks.add(stripped);
                }
                notes.put(current, blocks);
            } else if (current != null) {
                notes.get(current).add(paragraph);
            } else {
                plain.add(paragraph);
            }
        }
    }

    private JsonNode stripPrefix(JsonNode paragraph, int prefixLength) {
        ObjectNode copy = (ObjectNode) paragraph.deepCopy();
        ArrayNode content = (ArrayNode) copy.get("content");
        ObjectNode first = (ObjectNode) content.get(0);
        String rest = first.get("text").asString().substring(prefixLength);
        if (rest.isEmpty()) {
            content.remove(0);
        } else {
            first.put("text", rest);
        }
        return copy;
    }

    private static String firstText(JsonNode paragraph) {
        JsonNode content = paragraph.get("content");
        if (content == null || content.isEmpty() || !content.get(0).has("text")) {
            return "";
        }
        return content.get(0).get("text").asString();
    }

    // ---- Blocks ----

    private void block(JsonNode block, ArrayNode out) {
        JsonNode content = block.get("content");
        switch (type(block)) {
            case "paragraph" -> out.add(pandoc("Para", inlines(content)));
            case "heading" -> {
                ArrayNode c = objectMapper.createArrayNode();
                c.add(block.get("attrs").get("level").asInt());
                c.add(emptyAttr());
                c.add(inlines(content));
                out.add(pandoc("Header", c));
            }
            case "bulletList" -> out.add(pandoc("BulletList", listItems(content)));
            case "orderedList" -> {
                JsonNode start = block.get("attrs").get("start");
                ArrayNode listAttributes = objectMapper.createArrayNode();
                listAttributes.add(start == null ? 1 : start.asInt());
                listAttributes.add(tag("Decimal"));
                listAttributes.add(tag("Period"));
                ArrayNode c = objectMapper.createArrayNode();
                c.add(listAttributes);
                c.add(listItems(content));
                out.add(pandoc("OrderedList", c));
            }
            case "blockquote" -> out.add(pandoc("BlockQuote", blocks(content)));
            case "codeBlock" -> {
                ArrayNode attr = emptyAttr();
                JsonNode language = block.get("attrs").get("language");
                if (language != null && !language.isNull() && !language.asString().isEmpty()) {
                    ((ArrayNode) attr.get(1)).add(language.asString());
                }
                ArrayNode c = objectMapper.createArrayNode();
                c.add(attr);
                c.add(content == null || content.isEmpty() ? "" : content.get(0).get("text").asString());
                out.add(pandoc("CodeBlock", c));
            }
            case "horizontalRule" -> out.add(tag("HorizontalRule"));
            case "figure" -> figure(block, out);
            case "table" -> out.add(table(block));
            default -> throw new IllegalArgumentException("Unexpected block type: " + type(block));
        }
    }

    private ArrayNode blocks(@Nullable JsonNode nodes) {
        ArrayNode out = objectMapper.createArrayNode();
        if (nodes != null) {
            for (JsonNode node : nodes) {
                block(node, out);
            }
        }
        return out;
    }

    private ArrayNode listItems(JsonNode items) {
        ArrayNode out = objectMapper.createArrayNode();
        for (JsonNode item : items) {
            out.add(blocks(item.get("content")));
        }
        return out;
    }

    private void figure(JsonNode figure, ArrayNode out) {
        JsonNode content = figure.get("content");
        JsonNode imageAttrs = content.get(0).get("attrs");
        JsonNode captionNode = content.size() > 1 ? content.get(1) : null;
        ArrayNode caption = captionNode == null ? objectMapper.createArrayNode() : inlines(captionNode.get("content"));
        String path = imageTarget.apply(UUID.fromString(imageAttrs.get("mediaId").asString()));
        if (path == null) {
            if (!caption.isEmpty()) {
                out.add(pandoc("Para", caption));
            }
            return;
        }
        JsonNode altNode = imageAttrs.get("alt");
        String alt = altNode == null || altNode.isNull() ? "" : altNode.asString();
        ObjectNode image = image(alt, path);
        if (target == Target.MARKDOWN || caption.isEmpty()) {
            out.add(pandoc("Para", objectMapper.createArrayNode().add(image)));
            if (!caption.isEmpty()) {
                out.add(pandoc("Para", objectMapper.createArrayNode().add(pandoc("Emph", caption))));
            }
            return;
        }
        // Figure: [attr, [short caption, caption blocks], blocks]
        ArrayNode captionValue = objectMapper.createArrayNode();
        captionValue.addNull();
        captionValue.add(objectMapper.createArrayNode().add(pandoc("Plain", caption)));
        ArrayNode c = objectMapper.createArrayNode();
        c.add(emptyAttr());
        c.add(captionValue);
        c.add(objectMapper.createArrayNode().add(pandoc("Plain", objectMapper.createArrayNode().add(image))));
        out.add(pandoc("Figure", c));
    }

    private ObjectNode image(String alt, String path) {
        ArrayNode altInlines = objectMapper.createArrayNode();
        if (!alt.isEmpty()) {
            altInlines.add(pandoc("Str", objectMapper.getNodeFactory().stringNode(alt)));
        }
        ArrayNode targetPair = objectMapper.createArrayNode().add(path).add("");
        ArrayNode c = objectMapper.createArrayNode();
        c.add(emptyAttr());
        c.add(altInlines);
        c.add(targetPair);
        return pandoc("Image", c);
    }

    /** Table: [attr, caption, colspecs, head, bodies, foot]; leading all-header rows form the head. */
    private ObjectNode table(JsonNode table) {
        List<JsonNode> rows = new ArrayList<>();
        table.get("content").forEach(rows::add);
        int headRows = 0;
        while (headRows < rows.size() && allHeaderCells(rows.get(headRows))) {
            headRows++;
        }
        int columns = 0;
        if (!rows.isEmpty()) {
            for (JsonNode cell : rows.getFirst().get("content")) {
                columns += span(cell, "colspan");
            }
        }
        ArrayNode colSpecs = objectMapper.createArrayNode();
        for (int i = 0; i < columns; i++) {
            colSpecs.add(objectMapper.createArrayNode().add(tag("AlignDefault")).add(tag("ColWidthDefault")));
        }
        ArrayNode head = objectMapper.createArrayNode().add(emptyAttr()).add(rows(rows.subList(0, headRows)));
        ArrayNode body = objectMapper.createArrayNode();
        body.add(emptyAttr());
        body.add(0);
        body.add(objectMapper.createArrayNode());
        body.add(rows(rows.subList(headRows, rows.size())));
        ArrayNode foot = objectMapper.createArrayNode().add(emptyAttr()).add(objectMapper.createArrayNode());
        ArrayNode caption = objectMapper.createArrayNode().addNull().add(objectMapper.createArrayNode());
        ArrayNode c = objectMapper.createArrayNode();
        c.add(emptyAttr());
        c.add(caption);
        c.add(colSpecs);
        c.add(head);
        c.add(objectMapper.createArrayNode().add(body));
        c.add(foot);
        return pandoc("Table", c);
    }

    private ArrayNode rows(List<JsonNode> rows) {
        ArrayNode out = objectMapper.createArrayNode();
        for (JsonNode row : rows) {
            ArrayNode cells = objectMapper.createArrayNode();
            for (JsonNode cell : row.get("content")) {
                ArrayNode c = objectMapper.createArrayNode();
                c.add(emptyAttr());
                c.add(tag("AlignDefault"));
                c.add(span(cell, "rowspan"));
                c.add(span(cell, "colspan"));
                c.add(blocks(cell.get("content")));
                cells.add(c);
            }
            out.add(objectMapper.createArrayNode().add(emptyAttr()).add(cells));
        }
        return out;
    }

    private static boolean allHeaderCells(JsonNode row) {
        for (JsonNode cell : row.get("content")) {
            if (!"tableHeader".equals(type(cell))) {
                return false;
            }
        }
        return true;
    }

    private static int span(JsonNode cell, String name) {
        JsonNode value = cell.get("attrs") == null ? null : cell.get("attrs").get(name);
        return value == null || value.isNull() ? 1 : Math.max(1, value.asInt());
    }

    // ---- Inlines ----

    private ArrayNode inlines(@Nullable JsonNode nodes) {
        ArrayNode out = objectMapper.createArrayNode();
        if (nodes == null) {
            return out;
        }
        for (JsonNode node : nodes) {
            if ("hardBreak".equals(type(node))) {
                out.add(tag("LineBreak"));
            } else {
                text(node, out);
            }
        }
        return out;
    }

    private void text(JsonNode node, ArrayNode out) {
        Map<String, JsonNode> marks = new HashMap<>();
        JsonNode markArray = node.get("marks");
        if (markArray != null) {
            markArray.forEach(m -> marks.put(m.get("type").asString(), m));
        }
        for (ObjectNode piece : textWithNotes(node.get("text").asString(), marks.containsKey("code"))) {
            out.add(wrap(piece, marks));
        }
    }

    /** Splits a text at {@code [n]} markers of known notes; each marker becomes a Pandoc {@code Note}. */
    private List<ObjectNode> textWithNotes(String text, boolean code) {
        List<ObjectNode> pieces = new ArrayList<>();
        Matcher matcher = NOTE_MARKER.matcher(text);
        int from = 0;
        while (!code && matcher.find()) {
            List<JsonNode> note = notes.remove(Integer.valueOf(matcher.group(1)));
            if (note == null) {
                continue;
            }
            if (matcher.start() > from) {
                pieces.add(str(text.substring(from, matcher.start()), false));
            }
            ArrayNode noteBlocks = objectMapper.createArrayNode();
            note.forEach(p -> block(p, noteBlocks));
            pieces.add(pandoc("Note", noteBlocks));
            from = matcher.end();
        }
        if (from < text.length()) {
            pieces.add(str(text.substring(from), code));
        }
        return pieces;
    }

    private ObjectNode str(String text, boolean code) {
        if (code) {
            ArrayNode c = objectMapper.createArrayNode().add(emptyAttr()).add(text);
            return pandoc("Code", c);
        }
        return pandoc("Str", objectMapper.getNodeFactory().stringNode(text));
    }

    private ObjectNode wrap(ObjectNode inline, Map<String, JsonNode> marks) {
        if ("Note".equals(inline.get("t").asString())) {
            return inline;
        }
        ObjectNode current = inline;
        for (String mark : WRAP_ORDER) {
            JsonNode markNode = marks.get(mark);
            if (markNode == null) {
                continue;
            }
            ArrayNode children = objectMapper.createArrayNode().add(current);
            current = switch (mark) {
                case "bold" -> pandoc("Strong", children);
                case "italic" -> pandoc("Emph", children);
                case "strike" -> pandoc("Strikeout", children);
                case "subscript" -> pandoc("Subscript", children);
                case "superscript" -> pandoc("Superscript", children);
                case "link" -> {
                    JsonNode attrs = markNode.get("attrs");
                    JsonNode title = attrs.get("title");
                    ArrayNode targetPair = objectMapper.createArrayNode()
                            .add(attrs.get("href").asString())
                            .add(title == null || title.isNull() ? "" : title.asString());
                    ArrayNode c = objectMapper.createArrayNode().add(emptyAttr()).add(children).add(targetPair);
                    yield pandoc("Link", c);
                }
                default -> current;
            };
        }
        return current;
    }

    // ---- Helpers ----

    private ObjectNode pandoc(String type, JsonNode content) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("t", type);
        node.set("c", content);
        return node;
    }

    private ObjectNode tag(String type) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("t", type);
        return node;
    }

    private ArrayNode emptyAttr() {
        return objectMapper.createArrayNode().add("").add(objectMapper.createArrayNode())
                .add(objectMapper.createArrayNode());
    }

    private static String type(JsonNode node) {
        JsonNode type = node.get("type");
        return type == null ? "" : type.asString();
    }
}
