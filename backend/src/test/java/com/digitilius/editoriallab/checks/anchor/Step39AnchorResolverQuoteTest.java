// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Step39AnchorResolverQuoteTest {

    private static final Map<String, TextBlock> BLOCKS =
            Map.of("b_p1a0000002", new TextBlock("b_p1a0000002", "paragraph", "В версии 3.7 появился KRaft."));

    @Test
    void exactQuoteMatch() {
        Optional<ResolvedAnchor> resolved =
                AnchorResolver.resolveByQuoteExact(new AnchorDraft.ByQuote("b_p1a0000002", "KRaft"), BLOCKS);
        assertThat(resolved).isPresent();
        assertThat(resolved.get().quote()).isEqualTo("KRaft");
    }

    @Test
    void quoteMissIsEmpty() {
        Optional<ResolvedAnchor> resolved = AnchorResolver.resolveByQuoteExact(
                new AnchorDraft.ByQuote("b_p1a0000002", "missing"), BLOCKS);
        assertThat(resolved).isEmpty();
    }
}