// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

public record VersionDiffBlockDto(String blockId, String change, String authorKind) {}