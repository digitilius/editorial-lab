// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.CheckType;
import com.digitilius.editoriallab.api.generated.model.EditorialMemory;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MemoryScope;
import org.springframework.stereotype.Component;

@Component("editlab_MemoryApiMapper")
public class MemoryApiMapper {

    private final ArticleApiMapper articleApiMapper;

    public MemoryApiMapper(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public EditorialMemory toEditorialMemory(com.digitilius.editoriallab.entity.EditorialMemory entity) {
        CheckType apiCheckType = CheckType.fromValue(entity.getCheckType().getId());
        EditorialMemory.ScopeEnum apiScope = toApiScope(entity.getScope());
        EditorialMemory model = new EditorialMemory(
                entity.getId(),
                entity.getFingerprint(),
                apiCheckType,
                apiScope);
        if (entity.getQuote() != null) {
            model.setQuote(entity.getQuote());
        }
        Membership createdBy = entity.getCreatedByMembership();
        if (createdBy != null) {
            model.setCreatedBy(articleApiMapper.toMemberRef(createdBy));
        }
        if (entity.getCreatedDate() != null) {
            model.setCreatedAt(entity.getCreatedDate());
        }
        return model;
    }

    private static EditorialMemory.ScopeEnum toApiScope(MemoryScope scope) {
        return switch (scope) {
            case OFFICE -> EditorialMemory.ScopeEnum.OFFICE;
            case ARTICLE -> EditorialMemory.ScopeEnum.ARTICLE;
        };
    }
}