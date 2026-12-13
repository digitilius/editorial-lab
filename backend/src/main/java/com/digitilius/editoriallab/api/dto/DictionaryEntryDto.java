// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.util.List;
import java.util.UUID;

public record DictionaryEntryDto(
        UUID id,
        String term,
        List<String> variants,
        String preferred,
        String rule,
        String severity
) {
}