// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TextVersionSummaryDto(
        UUID id,
        int number,
        String reason,
        String authorKind,
        String model,
        String comment,
        MemberRefDto committedBy,
        OffsetDateTime createdAt,
        String hash
) {}