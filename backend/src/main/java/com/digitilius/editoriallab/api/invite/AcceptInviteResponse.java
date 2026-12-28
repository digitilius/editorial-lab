// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.invite;

import jakarta.validation.constraints.NotNull;

public record AcceptInviteResponse(@NotNull String username, @NotNull String loginHint) {
}
