// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step317NeighborBlockIdsTest {

    @Test
    void expandEmitIncludesNeighborsSkippingCodeBlock() {
        List<TextBlock> blocks = List.of(
                new TextBlock("a", "paragraph", "A"),
                new TextBlock("code", "codeBlock", "x"),
                new TextBlock("b", "paragraph", "B"),
                new TextBlock("c", "paragraph", "C"));
        Set<String> emit = NeighborBlockIds.expandEmit(blocks, Set.of("b"), 1);
        assertThat(emit).containsExactlyInAnyOrder("a", "b", "c");
        assertThat(emit).doesNotContain("code");
    }

    @Test
    void expandEmitAtDocumentEdge() {
        List<TextBlock> blocks = List.of(
                new TextBlock("a", "paragraph", "A"), new TextBlock("b", "paragraph", "B"));
        assertThat(NeighborBlockIds.expandEmit(blocks, Set.of("a"), 1)).containsExactlyInAnyOrder("a", "b");
        assertThat(NeighborBlockIds.expandEmit(blocks, Set.of("b"), 1)).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void neighborContextSkipsCodeBlocks() {
        List<TextBlock> blocks = List.of(
                new TextBlock("a", "paragraph", "A"),
                new TextBlock("code", "codeBlock", "x"),
                new TextBlock("b", "paragraph", "B"));
        assertThat(NeighborBlockIds.neighborContext(blocks, "b", 1))
                .extracting(TextBlock::blockId)
                .containsExactly("a", "b");
    }
}