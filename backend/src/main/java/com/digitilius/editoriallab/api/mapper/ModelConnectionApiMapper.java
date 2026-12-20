// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.ModelConnectionPut;
import com.digitilius.editoriallab.service.ModelConnectionPutCommand;
import com.digitilius.editoriallab.service.ModelConnectionReadModel;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component("editlab_ModelConnectionApiMapper")
public class ModelConnectionApiMapper {

    public ModelConnectionPutCommand toCommand(ModelConnectionPut body) {
        return new ModelConnectionPutCommand(
                body.getProvider(),
                body.getModel(),
                body.getBaseUrl(),
                body.getApiKey(),
                body.getActive());
    }

    public com.digitilius.editoriallab.api.generated.model.ModelConnection toApi(ModelConnectionReadModel model) {
        com.digitilius.editoriallab.api.generated.model.ModelConnection api =
                new com.digitilius.editoriallab.api.generated.model.ModelConnection(
                        model.provider(), model.model(), model.active());
        api.setId(model.id());
        api.setSupportsWebSearch(model.supportsWebSearch());
        api.setApiKeyMasked(model.apiKeyMasked());
        api.setDataLeavesRussia(model.dataLeavesRussia());
        if (model.baseUrl() != null && !model.baseUrl().isBlank()) {
            api.setBaseUrl(JsonNullable.of(URI.create(model.baseUrl())));
        } else {
            api.setBaseUrl(JsonNullable.of(null));
        }
        return api;
    }
}