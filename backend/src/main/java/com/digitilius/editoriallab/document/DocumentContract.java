// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import java.util.Set;

/**
 * Closed node and mark type lists from {@code document-schema.md}.
 */
public final class DocumentContract {

    public static final int SCHEMA_VERSION = 1;

    static final String BLOCK_ID_PATTERN = "^b_[0-9a-z]{10}$";

    static final Set<String> NODE_TYPES = Set.of(
            "doc",
            "paragraph",
            "heading",
            "bulletList",
            "orderedList",
            "listItem",
            "blockquote",
            "codeBlock",
            "figure",
            "image",
            "figcaption",
            "table",
            "tableRow",
            "tableCell",
            "tableHeader",
            "horizontalRule",
            "footnotes",
            "hardBreak",
            "text");

    static final Set<String> MARK_TYPES =
            Set.of("bold", "italic", "code", "link", "strike", "subscript", "superscript");

    /** Node types that never carry {@code attrs.blockId}. */
    static final Set<String> WITHOUT_BLOCK_ID = Set.of("doc", "text", "hardBreak", "image");

    /** Text blocks for {@code plainText} and anchors. */
    static final Set<String> TEXT_BLOCKS = Set.of("paragraph", "heading", "codeBlock", "figcaption");

    private DocumentContract() {}
}