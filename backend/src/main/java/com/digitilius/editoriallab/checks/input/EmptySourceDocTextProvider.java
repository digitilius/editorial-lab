// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.SourceDocText;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component("editlab_EmptySourceDocTextProvider")
public class EmptySourceDocTextProvider implements SourceDocTextProvider {

    @Override
    public List<SourceDocText> textsForArticle(UUID articleId, UUID textVersionId) {
        return List.of();
    }
}