// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.dto;

import java.util.List;

public record ArticlePageDto(List<ArticleRefDto> items, long total, int page, int size) {}