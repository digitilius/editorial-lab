// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.DocumentContract;
import io.jmix.core.UuidProvider;
import org.springframework.lang.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Converts a Pandoc JSON AST (API 1.23) into a ProseMirror document of {@code document-schema.md}
 * ("Импорт и экспорт"). Block ids are not assigned here: {@code DocumentProcessor} does that.
 * <p>
 * Content the schema cannot hold is simplified or dropped, and a warning is recorded. One instance
 * converts one document.
 */
final class PandocAstReader {

    private static final List<String> MARK_ORDER =
            List.of("bold", "italic", "code", "link", "strike", "subscript", "superscript");

    /** A paragraph right after a figure that starts like this becomes the figure caption. */
    private static final Pattern CAPTION_START = Pattern.compile(
            "^\\s*(Рис\\.|Рисунок|Fig\\.|Figure)\\s*\\d", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern SUPPORTED_HREF = Pattern.compile("^(https?:|mailto:)", Pattern.CASE_INSENSITIVE);

    private static final int MAX_HEADING_LEVEL = 4;

    private final ObjectMapper objectMapper;
    private final ImportWarnings warnings = new ImportWarnings();
    private final Map<String, StagedImage> imagesBySource = new LinkedHashMap<>();
    private final List<ObjectNode> footnoteParagraphs = new ArrayList<>();
    private int footnoteCount;

    PandocAstReader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    ObjectNode read(JsonNode root) {
        requireApiVersion(root);
        List<ObjectNode> blocks = blocks(root.get("blocks"));
        attachCaptions(blocks);
        if (!footnoteParagraphs.isEmpty()) {
            ObjectNode footnotes = node("footnotes");
            footnotes.putArray("content").addAll(footnoteParagraphs);
            blocks.add(footnotes);
            warnings.add(ImportWarnings.FOOTNOTES);
        }
        if (blocks.isEmpty()) {
            blocks.add(node("paragraph"));
        }
        ObjectNode doc = objectMapper.createObjectNode();
        doc.put("type", "doc");
        doc.putObject("attrs").put("schemaVersion", DocumentContract.SCHEMA_VERSION);
        doc.putArray("content").addAll(blocks);
        return doc;
    }

    List<String> warnings() {
        return warnings.list();
    }

    List<StagedImage> images() {
        return List.copyOf(imagesBySource.values());
    }

    private static void requireApiVersion(JsonNode root) {
        JsonNode version = root == null ? null : root.get("pandoc-api-version");
        if (version == null || !version.isArray() || version.size() < 2
                || version.get(0).asInt() != 1 || version.get(1).asInt() != 23) {
            throw new PandocException(PandocException.Reason.FAILED,
                    "Unsupported Pandoc AST version: " + version + " (expected 1.23)");
        }
    }

    // ---- Blocks ----

    private List<ObjectNode> blocks(JsonNode pandocBlocks) {
        List<ObjectNode> out = new ArrayList<>();
        if (pandocBlocks != null) {
            for (JsonNode block : pandocBlocks) {
                block(block, out);
            }
        }
        return out;
    }

    private void block(JsonNode block, List<ObjectNode> out) {
        String type = type(block);
        JsonNode c = block.get("c");
        switch (type) {
            case "Plain", "Para" -> paragraphWithImages(c, out);
            case "LineBlock" -> {
                List<ObjectNode> inline = new ArrayList<>();
                for (int i = 0; i < c.size(); i++) {
                    if (i > 0) {
                        inline.add(node("hardBreak"));
                    }
                    inlines(c.get(i), List.of(), inline);
                }
                addParagraph(inline, out);
            }
            case "CodeBlock" -> {
                ObjectNode code = node("codeBlock");
                JsonNode classes = c.get(0).get(1);
                if (classes.size() > 0) {
                    attrs(code).put("language", classes.get(0).asString());
                }
                String text = c.get(1).asString();
                if (!text.isEmpty()) {
                    code.putArray("content").addObject().put("type", "text").put("text", text);
                }
                out.add(code);
            }
            case "RawBlock" -> warnings.add(ImportWarnings.RAW_CONTENT);
            case "BlockQuote" -> {
                List<ObjectNode> content = restrictToParagraphsAndLists(blocks(c));
                if (!content.isEmpty()) {
                    ObjectNode quote = node("blockquote");
                    quote.putArray("content").addAll(content);
                    out.add(quote);
                }
            }
            case "OrderedList" -> {
                ObjectNode list = list("orderedList", c.get(1));
                int start = c.get(0).get(0).asInt();
                if (list != null) {
                    if (start != 1) {
                        attrs(list).put("start", start);
                    }
                    out.add(list);
                }
            }
            case "BulletList" -> {
                ObjectNode list = list("bulletList", c);
                if (list != null) {
                    out.add(list);
                }
            }
            case "DefinitionList" -> {
                warnings.add(ImportWarnings.DEFINITION_LIST);
                for (JsonNode entry : c) {
                    List<ObjectNode> term = new ArrayList<>();
                    inlines(entry.get(0), List.of(mark("bold")), term);
                    addParagraph(term, out);
                    for (JsonNode definition : entry.get(1)) {
                        out.addAll(blocks(definition));
                    }
                }
            }
            case "Header" -> {
                List<ObjectNode> inline = new ArrayList<>();
                inlines(c.get(2), List.of(), inline);
                if (hasText(inline)) {
                    ObjectNode heading = node("heading");
                    attrs(heading).put("level", Math.min(c.get(0).asInt(), MAX_HEADING_LEVEL));
                    heading.putArray("content").addAll(inline);
                    out.add(heading);
                }
            }
            case "HorizontalRule" -> out.add(node("horizontalRule"));
            case "Table" -> table(c, out);
            case "Figure" -> figureBlock(c, out);
            case "Div" -> out.addAll(blocks(c.get(1)));
            case "Null" -> {
                // Nothing to convert.
            }
            default -> warnings.add(ImportWarnings.UNKNOWN_BLOCK);
        }
    }

    /** A paragraph; images standing in it become figures, the text around them stays a paragraph. */
    private void paragraphWithImages(JsonNode inlines, List<ObjectNode> out) {
        if (isTableOfContentsEntry(inlines)) {
            warnings.add(ImportWarnings.TABLE_OF_CONTENTS);
            return;
        }
        List<JsonNode> pending = new ArrayList<>();
        for (JsonNode inline : inlines) {
            if ("Image".equals(type(inline))) {
                flushParagraph(pending, out);
                out.add(imageFigure(inline, null));
            } else {
                pending.add(inline);
            }
        }
        flushParagraph(pending, out);
    }

    private void flushParagraph(List<JsonNode> pending, List<ObjectNode> out) {
        if (pending.isEmpty()) {
            return;
        }
        List<ObjectNode> inline = new ArrayList<>();
        inlineList(List.copyOf(pending), List.of(), inline);
        pending.clear();
        addParagraph(inline, out);
    }

    /**
     * Word table-of-contents entries are paragraphs made only of internal links (Pandoc rewrites the
     * {@code _Toc} bookmarks to heading ids such as {@code #authors-preface}).
     */
    private static boolean isTableOfContentsEntry(JsonNode inlines) {
        boolean tocLink = false;
        for (JsonNode inline : inlines) {
            String type = type(inline);
            if ("Link".equals(type) && inline.get("c").get(2).get(0).asString().startsWith("#")) {
                tocLink = true;
            } else if (!"Space".equals(type) && !"SoftBreak".equals(type)) {
                return false;
            }
        }
        return tocLink;
    }

    private void addParagraph(List<ObjectNode> inline, List<ObjectNode> out) {
        if (!hasText(inline)) {
            return;
        }
        ObjectNode paragraph = node("paragraph");
        paragraph.putArray("content").addAll(trimHardBreaks(inline));
        out.add(paragraph);
    }

    @Nullable
    private ObjectNode list(String type, JsonNode items) {
        ArrayNode listItems = objectMapper.createArrayNode();
        for (JsonNode item : items) {
            List<ObjectNode> content = restrictToParagraphsAndLists(blocks(item));
            if (content.isEmpty() || !"paragraph".equals(content.get(0).get("type").asString())) {
                content.addFirst(node("paragraph"));
            }
            ObjectNode listItem = node("listItem");
            listItem.putArray("content").addAll(content);
            listItems.add(listItem);
        }
        if (listItems.isEmpty()) {
            return null;
        }
        ObjectNode list = node(type);
        list.set("content", listItems);
        return list;
    }

    private void table(JsonNode c, List<ObjectNode> out) {
        ArrayNode rows = objectMapper.createArrayNode();
        rows(c.get(3).get(1), true, rows);
        for (JsonNode body : c.get(4)) {
            rows(body.get(2), true, rows);
            rows(body.get(3), false, rows);
        }
        rows(c.get(5).get(1), false, rows);
        if (!rows.isEmpty()) {
            ObjectNode table = node("table");
            table.set("content", rows);
            out.add(table);
        }
        // Caption: [short caption, blocks]; kept as paragraphs after the table.
        for (ObjectNode block : blocks(c.get(1).get(1))) {
            out.addAll(flattenToParagraphs(block, ImportWarnings.CELL_IMAGE_DROPPED));
        }
    }

    private void rows(JsonNode pandocRows, boolean header, ArrayNode rows) {
        for (JsonNode row : pandocRows) {
            ArrayNode cells = objectMapper.createArrayNode();
            for (JsonNode cell : row.get(1)) {
                // Cell: [attr, alignment, rowspan, colspan, blocks]
                List<ObjectNode> paragraphs = new ArrayList<>();
                for (ObjectNode block : blocks(cell.get(4))) {
                    if (!"paragraph".equals(block.get("type").asString())) {
                        warnings.add(ImportWarnings.CELL_SIMPLIFIED);
                    }
                    paragraphs.addAll(flattenToParagraphs(block, ImportWarnings.CELL_IMAGE_DROPPED));
                }
                if (paragraphs.isEmpty()) {
                    paragraphs.add(node("paragraph"));
                }
                ObjectNode tableCell = node(header ? "tableHeader" : "tableCell");
                attrs(tableCell).put("colspan", Math.max(1, cell.get(3).asInt()));
                attrs(tableCell).put("rowspan", Math.max(1, cell.get(2).asInt()));
                tableCell.putArray("content").addAll(paragraphs);
                cells.add(tableCell);
            }
            if (!cells.isEmpty()) {
                ObjectNode tableRow = node("tableRow");
                tableRow.set("content", cells);
                rows.add(tableRow);
            }
        }
    }

    /** Figure: [attr, caption, blocks]; every image becomes a figure, the caption goes to the last one. */
    private void figureBlock(JsonNode c, List<ObjectNode> out) {
        List<ObjectNode> caption = new ArrayList<>();
        for (ObjectNode block : blocks(c.get(1).get(1))) {
            for (ObjectNode paragraph : flattenToParagraphs(block, ImportWarnings.INLINE_IMAGE_DROPPED)) {
                if (!caption.isEmpty()) {
                    caption.add(node("hardBreak"));
                }
                contentOf(paragraph).forEach(n -> caption.add((ObjectNode) n));
            }
        }
        List<ObjectNode> inner = blocks(c.get(2));
        ObjectNode last = null;
        for (ObjectNode block : inner) {
            if ("figure".equals(block.get("type").asString())) {
                last = block;
            }
        }
        if (last != null && hasText(caption) && last.get("content").size() == 1) {
            ObjectNode figcaption = node("figcaption");
            figcaption.putArray("content").addAll(trimHardBreaks(caption));
            ((ArrayNode) last.get("content")).add(figcaption);
        } else if (last == null) {
            addParagraph(caption, inner);
        }
        out.addAll(inner);
    }

    private ObjectNode imageFigure(JsonNode image, @Nullable List<ObjectNode> caption) {
        // Image: [attr, alt inlines, [target, title]]
        JsonNode c = image.get("c");
        String source = c.get(2).get(0).asString();
        String alt = plainText(c.get(1)).strip();
        StagedImage staged = imagesBySource.computeIfAbsent(source,
                s -> new StagedImage(UuidProvider.createUuid(), s, alt.isEmpty() ? null : alt));
        ObjectNode imageNode = objectMapper.createObjectNode();
        imageNode.put("type", "image");
        ObjectNode attrs = imageNode.putObject("attrs");
        attrs.put("mediaId", staged.mediaId().toString());
        if (!alt.isEmpty()) {
            attrs.put("alt", alt);
        }
        ObjectNode figure = node("figure");
        ArrayNode content = figure.putArray("content");
        content.add(imageNode);
        if (caption != null && hasText(caption)) {
            ObjectNode figcaption = node("figcaption");
            figcaption.putArray("content").addAll(caption);
            content.add(figcaption);
        }
        return figure;
    }

    /** Moves a "Рис. N ..." paragraph that directly follows a figure without caption into that figure. */
    private void attachCaptions(List<ObjectNode> blocks) {
        for (int i = 0; i + 1 < blocks.size(); i++) {
            ObjectNode figure = blocks.get(i);
            ObjectNode next = blocks.get(i + 1);
            if ("figure".equals(figure.get("type").asString()) && figure.get("content").size() == 1
                    && "paragraph".equals(next.get("type").asString())
                    && (CAPTION_START.matcher(paragraphText(next)).find() || isWholeItalic(next))) {
                ObjectNode figcaption = node("figcaption");
                figcaption.set("content", isWholeItalic(next) ? withoutItalic(next.get("content")) : next.get("content"));
                ((ArrayNode) figure.get("content")).add(figcaption);
                blocks.remove(i + 1);
            }
        }
    }

    /**
     * A paragraph that is italic from start to end: the markdown export writes figure captions this way
     * ({@code *caption*} under the image), so it is read back as the caption.
     */
    private static boolean isWholeItalic(ObjectNode paragraph) {
        JsonNode content = paragraph.get("content");
        if (content == null || content.isEmpty()) {
            return false;
        }
        for (JsonNode node : content) {
            if (!"text".equals(node.get("type").asString())) {
                return false;
            }
            boolean italic = false;
            for (JsonNode mark : node.path("marks")) {
                italic |= "italic".equals(mark.get("type").asString());
            }
            if (!italic) {
                return false;
            }
        }
        return true;
    }

    private JsonNode withoutItalic(JsonNode content) {
        ArrayNode result = objectMapper.createArrayNode();
        for (JsonNode node : content) {
            ObjectNode copy = ((ObjectNode) node).deepCopy();
            ArrayNode marks = objectMapper.createArrayNode();
            for (JsonNode mark : node.path("marks")) {
                if (!"italic".equals(mark.get("type").asString())) {
                    marks.add(mark);
                }
            }
            if (marks.isEmpty()) {
                copy.remove("marks");
            } else {
                copy.set("marks", marks);
            }
            result.add(copy);
        }
        return result;
    }

    private List<ObjectNode> restrictToParagraphsAndLists(List<ObjectNode> blocks) {
        List<ObjectNode> out = new ArrayList<>();
        for (ObjectNode block : blocks) {
            String type = block.get("type").asString();
            if (type.equals("paragraph") || type.equals("bulletList") || type.equals("orderedList")) {
                out.add(block);
            } else {
                warnings.add(ImportWarnings.LIST_SIMPLIFIED);
                out.addAll(flattenToParagraphs(block, ImportWarnings.CELL_IMAGE_DROPPED));
            }
        }
        return out;
    }

    /** Reduces any converted block to plain paragraphs (for table cells, list items and quotes). */
    private List<ObjectNode> flattenToParagraphs(ObjectNode block, String imageWarning) {
        List<ObjectNode> out = new ArrayList<>();
        String type = block.get("type").asString();
        switch (type) {
            case "paragraph" -> out.add(block);
            case "heading" -> {
                ObjectNode paragraph = node("paragraph");
                paragraph.set("content", block.get("content"));
                out.add(paragraph);
            }
            case "codeBlock" -> {
                List<ObjectNode> inline = new ArrayList<>();
                JsonNode content = block.get("content");
                String text = content == null || content.isEmpty() ? "" : content.get(0).get("text").asString();
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    if (i > 0) {
                        inline.add(node("hardBreak"));
                    }
                    addText(inline, lines[i], List.of(mark("code")));
                }
                addParagraph(inline, out);
            }
            case "figure" -> {
                warnings.add(imageWarning);
                JsonNode content = block.get("content");
                if (content.size() > 1) {
                    ObjectNode paragraph = node("paragraph");
                    paragraph.set("content", content.get(1).get("content"));
                    out.add(paragraph);
                }
            }
            case "horizontalRule" -> {
                // Dropped: a rule carries no text.
            }
            default -> {
                // Containers: blockquote, lists, list items, tables, rows, cells.
                JsonNode content = block.get("content");
                if (content != null) {
                    for (JsonNode child : content) {
                        out.addAll(flattenToParagraphs((ObjectNode) child, imageWarning));
                    }
                }
            }
        }
        return out;
    }

    // ---- Inlines ----

    private void inlines(JsonNode pandocInlines, List<ObjectNode> marks, List<ObjectNode> out) {
        List<JsonNode> list = new ArrayList<>();
        pandocInlines.forEach(list::add);
        inlineList(list, marks, out);
    }

    private void inlineList(List<JsonNode> list, List<ObjectNode> marks, List<ObjectNode> out) {
        for (int i = 0; i < list.size(); i++) {
            String tag = htmlTag(list.get(i));
            int close = tag == null ? -1 : closingTag(list, i, tag);
            if (close > 0) {
                // GitHub-flavoured markdown has no sub/superscript syntax: Pandoc writes <sub>/<sup>.
                ObjectNode mark = mark(tag.equals("sub") ? "subscript" : "superscript");
                for (JsonNode inner : list.subList(i + 1, close)) {
                    inline(inner, withMark(marks, mark), out);
                }
                i = close;
            } else {
                inline(list.get(i), marks, out);
            }
        }
    }

    /** {@code sub} or {@code sup} for an HTML opening tag of those elements, otherwise {@code null}. */
    @Nullable
    private static String htmlTag(JsonNode inline) {
        if (!"RawInline".equals(type(inline)) || !"html".equals(inline.get("c").get(0).asString())) {
            return null;
        }
        String raw = inline.get("c").get(1).asString().trim().toLowerCase(Locale.ROOT);
        return raw.equals("<sub>") ? "sub" : raw.equals("<sup>") ? "sup" : null;
    }

    private static int closingTag(List<JsonNode> inlines, int open, String tag) {
        for (int j = open + 1; j < inlines.size(); j++) {
            JsonNode inline = inlines.get(j);
            if ("RawInline".equals(type(inline)) && "html".equals(inline.get("c").get(0).asString())
                    && inline.get("c").get(1).asString().trim().equalsIgnoreCase("</" + tag + ">")) {
                return j;
            }
        }
        return -1;
    }

    private void inline(JsonNode inline, List<ObjectNode> marks, List<ObjectNode> out) {
        String type = type(inline);
        JsonNode c = inline.get("c");
        switch (type) {
            case "Str" -> addText(out, c.asString(), marks);
            case "Space", "SoftBreak" -> addText(out, " ", marks);
            case "LineBreak" -> out.add(node("hardBreak"));
            case "Emph" -> inlines(c, withMark(marks, mark("italic")), out);
            case "Strong" -> inlines(c, withMark(marks, mark("bold")), out);
            case "Strikeout" -> inlines(c, withMark(marks, mark("strike")), out);
            case "Superscript" -> inlines(c, withMark(marks, mark("superscript")), out);
            case "Subscript" -> inlines(c, withMark(marks, mark("subscript")), out);
            case "Underline", "SmallCaps" -> inlines(c, marks, out);
            case "Span" -> inlines(c.get(1), marks, out);
            case "Cite" -> inlines(c.get(1), marks, out);
            case "Quoted" -> {
                boolean single = "SingleQuote".equals(type(c.get(0)));
                addText(out, single ? "‘" : "“", marks);
                inlines(c.get(1), marks, out);
                addText(out, single ? "’" : "”", marks);
            }
            case "Code" -> addText(out, c.get(1).asString(), withMark(marks, mark("code")));
            case "Math" -> {
                warnings.add(ImportWarnings.MATH);
                addText(out, c.get(1).asString(), marks);
            }
            case "RawInline" -> warnings.add(ImportWarnings.RAW_CONTENT);
            case "Link" -> {
                String href = c.get(2).get(0).asString();
                if (SUPPORTED_HREF.matcher(href).find()) {
                    ObjectNode link = mark("link");
                    ObjectNode attrs = link.putObject("attrs");
                    attrs.put("href", href);
                    String title = c.get(2).get(1).asString();
                    if (!title.isEmpty()) {
                        attrs.put("title", title);
                    }
                    inlines(c.get(1), withMark(marks, link), out);
                } else {
                    if (!href.startsWith("#")) {
                        warnings.add(ImportWarnings.UNSUPPORTED_LINK);
                    }
                    inlines(c.get(1), marks, out);
                }
            }
            case "Image" -> warnings.add(ImportWarnings.INLINE_IMAGE_DROPPED);
            case "Note" -> footnote(c, out);
            default -> warnings.add(ImportWarnings.UNKNOWN_BLOCK);
        }
    }

    /** Footnote: "[n]" stays in the text, the note text goes to the footnotes block as "[n] ...". */
    private void footnote(JsonNode noteBlocks, List<ObjectNode> out) {
        int number = ++footnoteCount;
        addText(out, "[" + number + "]", List.of());
        boolean first = true;
        for (ObjectNode block : blocks(noteBlocks)) {
            for (ObjectNode paragraph : flattenToParagraphs(block, ImportWarnings.CELL_IMAGE_DROPPED)) {
                if (first) {
                    List<ObjectNode> inline = new ArrayList<>();
                    addText(inline, "[" + number + "] ", List.of());
                    contentOf(paragraph).forEach(n -> inline.add((ObjectNode) n));
                    ObjectNode numbered = node("paragraph");
                    numbered.putArray("content").addAll(mergeTexts(inline));
                    footnoteParagraphs.add(numbered);
                    first = false;
                } else {
                    footnoteParagraphs.add(paragraph);
                }
            }
        }
        if (first) {
            ObjectNode numbered = node("paragraph");
            numbered.putArray("content").addObject().put("type", "text").put("text", "[" + number + "]");
            footnoteParagraphs.add(numbered);
        }
    }

    private void addText(List<ObjectNode> out, String text, List<ObjectNode> marks) {
        if (text.isEmpty()) {
            return;
        }
        if (!out.isEmpty()) {
            ObjectNode last = out.getLast();
            if ("text".equals(last.get("type").asString()) && sameMarks(last, marks)) {
                last.put("text", last.get("text").asString() + text);
                return;
            }
        }
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", "text");
        node.put("text", text);
        if (!marks.isEmpty()) {
            ArrayNode array = node.putArray("marks");
            marks.forEach(m -> array.add(m.deepCopy()));
        }
        out.add(node);
    }

    private List<ObjectNode> mergeTexts(List<ObjectNode> inline) {
        List<ObjectNode> out = new ArrayList<>();
        for (ObjectNode node : inline) {
            if ("text".equals(node.get("type").asString())) {
                List<ObjectNode> marks = new ArrayList<>();
                JsonNode array = node.get("marks");
                if (array != null) {
                    array.forEach(m -> marks.add((ObjectNode) m));
                }
                addText(out, node.get("text").asString(), marks);
            } else {
                out.add(node);
            }
        }
        return out;
    }

    private static boolean sameMarks(ObjectNode text, List<ObjectNode> marks) {
        JsonNode existing = text.get("marks");
        int size = existing == null ? 0 : existing.size();
        if (size != marks.size()) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!existing.get(i).equals(marks.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static List<ObjectNode> withMark(List<ObjectNode> marks, ObjectNode mark) {
        String type = mark.get("type").asString();
        List<ObjectNode> result = new ArrayList<>();
        for (ObjectNode existing : marks) {
            if (!existing.get("type").asString().equals(type)) {
                result.add(existing);
            }
        }
        result.add(mark);
        result.sort((a, b) -> Integer.compare(
                MARK_ORDER.indexOf(a.get("type").asString()), MARK_ORDER.indexOf(b.get("type").asString())));
        return result;
    }

    // ---- Helpers ----

    private static ObjectNode attrs(ObjectNode node) {
        return (ObjectNode) node.get("attrs");
    }

    private static List<JsonNode> contentOf(ObjectNode node) {
        List<JsonNode> result = new ArrayList<>();
        JsonNode content = node.get("content");
        if (content != null) {
            content.forEach(result::add);
        }
        return result;
    }

    private ObjectNode node(String type) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", type);
        if (!type.equals("hardBreak")) {
            node.putObject("attrs");
        }
        return node;
    }

    private ObjectNode mark(String type) {
        ObjectNode mark = objectMapper.createObjectNode();
        mark.put("type", type);
        return mark;
    }

    private static String type(JsonNode node) {
        JsonNode t = node.get("t");
        return t == null ? "" : t.asString();
    }

    private static boolean hasText(List<ObjectNode> inline) {
        for (ObjectNode node : inline) {
            if ("text".equals(node.get("type").asString()) && !node.get("text").asString().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static List<ObjectNode> trimHardBreaks(List<ObjectNode> inline) {
        int from = 0;
        int to = inline.size();
        while (from < to && "hardBreak".equals(inline.get(from).get("type").asString())) {
            from++;
        }
        while (to > from && "hardBreak".equals(inline.get(to - 1).get("type").asString())) {
            to--;
        }
        return inline.subList(from, to);
    }

    private static String paragraphText(ObjectNode paragraph) {
        StringBuilder text = new StringBuilder();
        JsonNode content = paragraph.get("content");
        if (content != null) {
            for (JsonNode node : content) {
                if (node.has("text")) {
                    text.append(node.get("text").asString());
                }
            }
        }
        return text.toString();
    }

    private static String plainText(JsonNode pandocInlines) {
        StringBuilder text = new StringBuilder();
        for (JsonNode inline : pandocInlines) {
            switch (type(inline)) {
                case "Str" -> text.append(inline.get("c").asString());
                case "Space", "SoftBreak", "LineBreak" -> text.append(' ');
                case "Code", "Math" -> text.append(inline.get("c").get(1).asString());
                case "Emph", "Strong", "Strikeout", "Superscript", "Subscript", "Underline", "SmallCaps" ->
                        text.append(plainText(inline.get("c")));
                case "Span", "Cite", "Link", "Quoted" -> text.append(plainText(inline.get("c").get(1)));
                default -> {
                    // Notes, images and raw content carry no alt text.
                }
            }
        }
        return text.toString();
    }
}
