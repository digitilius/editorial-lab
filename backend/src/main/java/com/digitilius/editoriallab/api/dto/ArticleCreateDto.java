// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.time.LocalDate;
import java.util.UUID;

public record ArticleCreateDto(
        UUID office,
        String title,
        String source,
        String requirementsText,
        LocalDate deadline,
        String text,
        UUID importId
) {}