// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class LlmCheckInputs {

    private LlmCheckInputs() {}

    public static CheckInput minimalBlocks(String blockId, String blockText) {
        TextBlock block = new TextBlock(blockId, "paragraph", blockText);
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                List.of(block),
                Set.of(),
                blockText,
                null,
                new OfficeRules(null, List.of(), Set.of()),
                null,
                List.of(),
                null,
                null);
    }

    public static CheckInput twoBlocks(String id1, String text1, String id2, String text2) {
        TextBlock first = new TextBlock(id1, "paragraph", text1);
        TextBlock second = new TextBlock(id2, "paragraph", text2);
        String plain = text1 + text2;
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                List.of(first, second),
                Set.of(),
                plain,
                null,
                new OfficeRules(null, List.of(), Set.of()),
                null,
                List.of(),
                null,
                null);
    }

    public static CheckInput withRequirements(
            String requirementsText, List<TextBlock> blocks, Set<String> changedBlockIds) {
        String plain = blocks.stream().map(TextBlock::text).reduce("", String::concat);
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                blocks,
                changedBlockIds,
                plain,
                null,
                new OfficeRules(null, List.of(), Set.of()),
                requirementsText,
                List.of(),
                null,
                null);
    }

    public static CheckInput withSources(
            List<TextBlock> blocks, List<SourceDocText> sources, Set<String> changedBlockIds) {
        String plain = blocks.stream().map(TextBlock::text).reduce("", String::concat);
        List<SourceDocText> sourceList = sources == null ? List.of() : sources;
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                blocks,
                changedBlockIds,
                plain,
                null,
                new OfficeRules(null, List.of(), Set.of()),
                null,
                sourceList,
                null,
                null);
    }
}