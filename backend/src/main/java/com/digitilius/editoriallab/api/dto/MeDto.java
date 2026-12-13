// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.util.List;
import java.util.UUID;

public record MeDto(
        UUID id,
        String username,
        String email,
        String firstName,
        String lastName,
        List<MembershipDto> memberships,
        UUID defaultOffice
) {
}