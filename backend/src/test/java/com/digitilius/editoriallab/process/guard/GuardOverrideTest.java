// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.process.OverrideReasonRequiredException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GuardOverrideTest {

    private static final GuardResult WITH_BLOCKERS =
            new GuardResult(List.of(new Blocker(BlockerKind.FINDING, UUID.randomUUID(), "x")), true);

    @Test
    void canOverrideWhenEditorAndBlockersPresent() {
        assertThat(GuardOverride.canOverride(GuardedTransition.CLOSE_MEANING, MembershipRole.EDITOR, WITH_BLOCKERS))
                .isTrue();
    }

    @Test
    void canOverrideFalseForAuthorEmptyBlockersOrPublish() {
        assertThat(GuardOverride.canOverride(GuardedTransition.CLOSE_MEANING, MembershipRole.AUTHOR, WITH_BLOCKERS))
                .isFalse();
        assertThat(GuardOverride.canOverride(
                        GuardedTransition.CLOSE_MEANING, MembershipRole.EDITOR, GuardResult.empty()))
                .isFalse();
        assertThat(GuardOverride.canOverride(GuardedTransition.PUBLISH, MembershipRole.EDITOR, WITH_BLOCKERS))
                .isFalse();
    }

    @Test
    void validateOverrideReasonRejectsBlank() {
        assertThatThrownBy(() -> GuardOverride.validateOverrideReason("  "))
                .isInstanceOf(OverrideReasonRequiredException.class)
                .hasMessageContaining("Override reason is required");
    }

    @Test
    void validateOverrideReasonAcceptsNonBlank() {
        GuardOverride.validateOverrideReason("editor note");
    }
}