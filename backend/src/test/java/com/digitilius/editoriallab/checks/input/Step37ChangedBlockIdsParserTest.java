// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Step37ChangedBlockIdsParserTest {

    @Test
    void parsesStringArray() {
        assertThat(ChangedBlockIdsParser.parse("[\"b1\",\"b2\"]")).isEqualTo(Set.of("b1", "b2"));
    }

    @Test
    void nullOrBlankReturnsEmpty() {
        assertThat(ChangedBlockIdsParser.parse(null)).isEmpty();
        assertThat(ChangedBlockIdsParser.parse("  ")).isEmpty();
    }

    @Test
    void malformedJsonThrows() {
        assertThatThrownBy(() -> ChangedBlockIdsParser.parse("{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChangedBlockIdsParser.parse("not-json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nonStringElementsThrow() {
        assertThatThrownBy(() -> ChangedBlockIdsParser.parse("[1]"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}