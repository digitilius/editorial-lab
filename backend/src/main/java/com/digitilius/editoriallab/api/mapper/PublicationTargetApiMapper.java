// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.PublicationAdapterType;
import com.digitilius.editoriallab.api.generated.model.PublicationTarget;
import com.digitilius.editoriallab.entity.EditorialOffice;
import org.springframework.stereotype.Component;

@Component("editlab_PublicationTargetApiMapper")
public class PublicationTargetApiMapper {

    private final ArticleApiMapper articleApiMapper;

    public PublicationTargetApiMapper(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public PublicationTarget toApi(com.digitilius.editoriallab.entity.PublicationTarget entity) {
        PublicationTarget model = new PublicationTarget();
        model.setId(entity.getId());
        EditorialOffice office = entity.getOffice();
        if (office != null) {
            model.setOffice(articleApiMapper.toOfficeRef(office));
        }
        model.setAdapterType(PublicationAdapterType.fromValue(entity.getAdapterType()));
        model.setTargetKey(entity.getTargetKey());
        try {
            model.setEndpoint(java.net.URI.create(entity.getEndpoint()));
        } catch (IllegalArgumentException exception) {
            model.setEndpoint(null);
        }
        model.setActive(entity.getActive());
        return model;
    }
}