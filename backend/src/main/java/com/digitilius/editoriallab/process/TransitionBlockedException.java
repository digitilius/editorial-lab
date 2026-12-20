// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.process.guard.Blocker;
import java.util.List;

/** Thrown when a guarded panel action is blocked and not overridden (mapped to 422 in the API layer). */
public final class TransitionBlockedException extends RuntimeException {

    private final List<Blocker> blockers;

    public TransitionBlockedException(List<Blocker> blockers) {
        super("Transition is blocked");
        this.blockers = List.copyOf(blockers);
    }

    public List<Blocker> getBlockers() {
        return blockers;
    }
}
