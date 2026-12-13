// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.repository;

import com.digitilius.editoriallab.entity.Article;
import io.jmix.core.repository.JmixDataRepository;

import java.util.UUID;

public interface ArticleRepository extends JmixDataRepository<Article, UUID> {
}