// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.process.OverrideReasonRequiredException;
import org.springframework.lang.Nullable;

public final class GuardOverride {

    private GuardOverride() {}

    public static boolean canOverride(
            GuardedTransition transition, @Nullable MembershipRole role, @Nullable GuardResult result) {
        return role == MembershipRole.EDITOR
                && TransitionRules.spec(transition).overrideAllowed()
                && result != null
                && !result.blockers().isEmpty();
    }

    public static void validateNonBlankReason(@Nullable String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw new OverrideReasonRequiredException(message);
        }
    }

    public static void validateOverrideReason(@Nullable String reason) {
        validateNonBlankReason(reason, "Override reason is required");
    }
}
