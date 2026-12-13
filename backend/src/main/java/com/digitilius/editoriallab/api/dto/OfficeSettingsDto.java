// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

public record OfficeSettingsDto(
        JsonNode typographyRules,
        List<String> enabledChecks,
        UUID styleguide,
        UUID glossary
) {
}