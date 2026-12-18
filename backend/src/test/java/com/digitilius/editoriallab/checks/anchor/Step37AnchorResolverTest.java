// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Step37AnchorResolverTest {

    private static final String BLOCK_TEXT = "В версии 3.7 появился KRaft.";

    private static final Map<String, TextBlock> BLOCKS =
            Map.of("b_p1a0000002", new TextBlock("b_p1a0000002", "paragraph", BLOCK_TEXT));

    @Test
    void extractsQuotePrefixAndSuffix() {
        int start = BLOCK_TEXT.indexOf("3.7");
        int end = start + 3;
        ResolvedAnchor anchor = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets("b_p1a0000002", start, end), BLOCKS);

        assertThat(anchor.quote()).isEqualTo("3.7");
        assertThat(anchor.prefix()).endsWith("версии ");
        assertThat(anchor.suffix()).startsWith(" появился");
        assertThat(anchor.prefix().length()).isLessThanOrEqualTo(AnchorResolver.CONTEXT_MAX_LEN);
        assertThat(anchor.suffix().length()).isLessThanOrEqualTo(AnchorResolver.CONTEXT_MAX_LEN);
    }

    @Test
    void rangeAtBlockStartHasEmptyPrefix() {
        ResolvedAnchor anchor =
                AnchorResolver.resolveByOffsets(new AnchorDraft.ByOffsets("b_p1a0000002", 0, 2), BLOCKS);
        assertThat(anchor.prefix()).isEmpty();
        assertThat(anchor.quote()).isEqualTo("В ");
    }

    @Test
    void rangeAtBlockEndHasEmptySuffix() {
        int len = BLOCK_TEXT.length();
        ResolvedAnchor anchor = AnchorResolver.resolveByOffsets(
                new AnchorDraft.ByOffsets("b_p1a0000002", len - 1, len), BLOCKS);
        assertThat(anchor.suffix()).isEmpty();
    }

    @Test
    void pointAnchorHasEmptyQuote() {
        ResolvedAnchor anchor =
                AnchorResolver.resolveByOffsets(new AnchorDraft.ByOffsets("b_p1a0000002", 5, 5), BLOCKS);
        assertThat(anchor.quote()).isEmpty();
    }

    @Test
    void invalidOffsetsThrow() {
        assertThatThrownBy(() -> AnchorResolver.resolveByOffsets(
                        new AnchorDraft.ByOffsets("b_p1a0000002", 3, 2), BLOCKS))
                .isInstanceOf(AnchorBoundsException.class);
        assertThatThrownBy(() -> AnchorResolver.resolveByOffsets(
                        new AnchorDraft.ByOffsets("b_p1a0000002", 0, BLOCK_TEXT.length() + 1), BLOCKS))
                .isInstanceOf(AnchorBoundsException.class);
    }

    @Test
    void unknownBlockIdThrows() {
        assertThatThrownBy(() -> AnchorResolver.resolveByOffsets(
                        new AnchorDraft.ByOffsets("b_missing000", 0, 1), BLOCKS))
                .isInstanceOf(AnchorBoundsException.class)
                .hasMessageContaining("Unknown blockId");
    }

    @Test
    void byQuoteResolutionNotSupported() {
        assertThatThrownBy(() -> AnchorResolver.resolve(new AnchorDraft.ByQuote("b_p1a0000002", "KRaft"), BLOCKS))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}