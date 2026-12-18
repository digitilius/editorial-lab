// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Discussion;
import com.digitilius.editoriallab.entity.Membership;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Component;

@Component("editlab_DiscussionApiMapper")
public class DiscussionApiMapper {

    private final ArticleApiMapper articleApiMapper;

    public DiscussionApiMapper(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public Discussion toDiscussion(com.digitilius.editoriallab.entity.Discussion entity) {
        Membership author = entity.getAuthor();
        Discussion model = new Discussion(
                entity.getId(),
                articleApiMapper.toMemberRef(author),
                entity.getText(),
                entity.getCreatedDate());
        com.digitilius.editoriallab.entity.Discussion parent = entity.getParent();
        model.setParent(parent != null ? JsonNullable.of(parent.getId()) : JsonNullable.of(null));
        Boolean resolved = entity.getResolved();
        if (resolved != null) {
            model.setResolved(resolved);
        }
        return model;
    }
}