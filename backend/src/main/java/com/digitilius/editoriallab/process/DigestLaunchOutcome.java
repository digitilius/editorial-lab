// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import java.util.UUID;

/**
 * Result of {@link DigestProcessStarter} manual or scheduled launch.
 */
public sealed interface DigestLaunchOutcome {

    record Started(UUID digestId, String processInstanceId) implements DigestLaunchOutcome {
    }

    record SkippedActiveDigest(UUID existingDigestId) implements DigestLaunchOutcome {
    }

    record SkippedEngineDisabled() implements DigestLaunchOutcome {
    }

    record FailedEngine() implements DigestLaunchOutcome {
    }

    record SkippedDuplicateSlot() implements DigestLaunchOutcome {
    }
}