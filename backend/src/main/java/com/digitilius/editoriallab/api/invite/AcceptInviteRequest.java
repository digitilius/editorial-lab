// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.invite;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptInviteRequest(
        @NotBlank @Size(min = 1, max = 255) String name,
        @NotBlank @Email @Size(max = 64) String email,
        @NotBlank @Size(min = 10, max = 128) String password) {
}