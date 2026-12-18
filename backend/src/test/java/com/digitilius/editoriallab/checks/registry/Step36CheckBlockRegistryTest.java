// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.registry;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Step36CheckBlockRegistryTest {

    @Test
    void emptyRegistry() {
        CheckBlockRegistry registry = new CheckBlockRegistry(List.of());

        assertThat(registry.all()).isEmpty();
        assertThat(registry.findById("any")).isEmpty();
        assertThat(registry.byCheckType(CheckType.STYLE)).isEmpty();
    }

    @Test
    void indexesBlocksByIdTypeAndPreservesOrder() {
        CheckBlock first = stub("style.repeats", CheckType.STYLE);
        CheckBlock second = stub("typography.rules", CheckType.TYPOGRAPHY);
        CheckBlock third = stub("style.long-sentences", CheckType.STYLE);

        CheckBlockRegistry registry = new CheckBlockRegistry(List.of(first, second, third));

        assertThat(registry.findById("style.repeats")).contains(first);
        assertThat(registry.findById("missing")).isEmpty();

        assertThat(registry.byCheckType(CheckType.STYLE)).containsExactly(first, third);
        assertThat(registry.byCheckType(CheckType.FACTS)).isEmpty();

        assertThat(registry.all()).containsExactly(first, second, third);
    }

    @Test
    void duplicateIdFailsAtStartup() {
        CheckBlock a = stub("dup.id", CheckType.STYLE);
        CheckBlock b = stub("dup.id", CheckType.GLOSSARY);

        assertThatThrownBy(() -> new CheckBlockRegistry(List.of(a, b)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dup.id")
                .hasMessageContaining(a.getClass().getName())
                .hasMessageContaining(b.getClass().getName());
    }

    @Test
    void invalidDescriptorFailsAtStartup() {
        CheckBlock nullDescriptor = new CheckBlock() {
            @Override
            public BlockDescriptor descriptor() {
                return null;
            }

            @Override
            public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
                throw new UnsupportedOperationException();
            }
        };

        assertThatThrownBy(() -> new CheckBlockRegistry(List.of(nullDescriptor)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("null descriptor");

        CheckBlock blankId = stub("  ", CheckType.STYLE);
        assertThatThrownBy(() -> new CheckBlockRegistry(List.of(blankId)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("blank");

        CheckBlock nullCheckType = new CheckBlock() {
            @Override
            public BlockDescriptor descriptor() {
                return new BlockDescriptor(
                        "ok.id",
                        null,
                        BlockEngine.DETERMINISTIC,
                        BlockScope.BLOCK,
                        1,
                        Set.of(),
                        Duration.ofSeconds(30),
                        false);
            }

            @Override
            public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
                throw new UnsupportedOperationException();
            }
        };

        assertThatThrownBy(() -> new CheckBlockRegistry(List.of(nullCheckType)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("checkType")
                .hasMessageContaining("ok.id");
    }

    @Test
    void returnedListsAreUnmodifiable() {
        CheckBlockRegistry registry =
                new CheckBlockRegistry(List.of(stub("a", CheckType.STYLE), stub("b", CheckType.STYLE)));

        assertThatThrownBy(() -> registry.all().add(stub("c", CheckType.STYLE)))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThatThrownBy(() -> registry.byCheckType(CheckType.STYLE).clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void blockDescriptorCopiesPromptCodes() {
        Set<String> codes = new HashSet<>();
        codes.add("check.one");

        BlockDescriptor descriptor =
                new BlockDescriptor(
                        "x",
                        CheckType.STYLE,
                        BlockEngine.LLM,
                        BlockScope.BLOCK,
                        1,
                        codes,
                        Duration.ofMinutes(5),
                        false);

        codes.add("check.two");
        assertThat(descriptor.promptCodes()).containsExactly("check.one");

        List<String> mutableCopy = new ArrayList<>(descriptor.promptCodes());
        mutableCopy.add("check.three");
        assertThat(descriptor.promptCodes()).containsExactly("check.one");
    }

    private static CheckBlock stub(String id, CheckType checkType) {
        return new StubCheckBlock(id, checkType);
    }

    private static final class StubCheckBlock implements CheckBlock {
        private final BlockDescriptor descriptor;

        StubCheckBlock(String id, CheckType checkType) {
            this.descriptor =
                    new BlockDescriptor(
                            id,
                            checkType,
                            BlockEngine.DETERMINISTIC,
                            BlockScope.BLOCK,
                            1,
                            Set.of(),
                            Duration.ofSeconds(30),
                            false);
        }

        @Override
        public BlockDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
            return new BlockResult(List.of(), null, null);
        }
    }
}