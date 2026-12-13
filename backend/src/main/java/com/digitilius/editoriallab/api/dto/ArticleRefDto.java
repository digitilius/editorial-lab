// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.util.UUID;

public record ArticleRefDto(UUID id, String title, OfficeRefDto office, String state) {}