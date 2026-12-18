// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.input.ChangedBlockIdsParser;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.RunScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Shared rules for which block jobs belong to a {@link CheckRun}. */
public final class CheckRunScheduling {

    private CheckRunScheduling() {}

    public static List<String> scheduledBlockDescriptorIds(
            CheckType checkType,
            RunScope scope,
            Set<String> changedBlockIds,
            CheckBlockRegistry registry) {
        List<CheckBlock> blocks = registry.byCheckType(checkType);
        if (blocks.isEmpty()) {
            return List.of();
        }

        boolean skipAllBlockScoped = scope == RunScope.CHANGED_BLOCKS && changedBlockIds.isEmpty();

        List<String> descriptorIds = new ArrayList<>();
        for (CheckBlock block : blocks) {
            if (block.descriptor().scope() == BlockScope.BLOCK && skipAllBlockScoped) {
                continue;
            }
            descriptorIds.add(block.descriptor().id());
        }
        return descriptorIds;
    }

    public static Set<String> changedBlockIds(CheckRun run) {
        if (run.getScope() == RunScope.FULL) {
            return Set.of();
        }
        return ChangedBlockIdsParser.parse(run.getBlockIds());
    }
}