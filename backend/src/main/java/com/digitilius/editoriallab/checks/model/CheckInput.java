// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.document.IntRange;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** Assembled input for one check block invocation. */
public record CheckInput(
        UUID runId,
        UUID articleId,
        UUID officeId,
        UUID versionId,
        int versionNumber,
        List<TextBlock> blocks,
        Set<String> changedBlockIds,
        String plainText,
        Map<String, IntRange> blockRanges,
        OfficeRules rules,
        @Nullable String requirementsText,
        List<SourceDocText> sources,
        @Nullable PlatformProfile platform,
        Map<String, PromptVersionRef> prompts) {

    public CheckInput {
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
        changedBlockIds = changedBlockIds == null ? Set.of() : Set.copyOf(changedBlockIds);
        blockRanges = blockRanges == null ? Map.of() : Map.copyOf(blockRanges);
        sources = sources == null ? List.of() : List.copyOf(sources);
        prompts = prompts == null ? Map.of() : Map.copyOf(prompts);
    }

    public CheckInput withPrompts(Map<String, PromptVersionRef> prompts) {
        return new CheckInput(
                runId,
                articleId,
                officeId,
                versionId,
                versionNumber,
                blocks,
                changedBlockIds,
                plainText,
                blockRanges,
                rules,
                requirementsText,
                sources,
                platform,
                prompts);
    }
}