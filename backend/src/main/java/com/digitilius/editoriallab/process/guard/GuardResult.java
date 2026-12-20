// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import java.util.List;

public record GuardResult(List<Blocker> blockers, boolean overridable) {

    public static GuardResult empty() {
        return new GuardResult(List.of(), false);
    }
}