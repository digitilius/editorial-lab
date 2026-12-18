// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentTextIndexTest {

    @Test
    void blocksByIdFailsOnDuplicateBlockId() {
        DocumentTextIndex index = new DocumentTextIndex(
                List.of(
                        new TextBlockSlice("b_dup0000001", "paragraph", "a"),
                        new TextBlockSlice("b_dup0000001", "paragraph", "b")),
                "",
                java.util.Map.of());

        assertThatThrownBy(index::blocksById)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b_dup0000001");
    }
}