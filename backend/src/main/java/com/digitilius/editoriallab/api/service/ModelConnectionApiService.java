// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.ModelConnectionPut;
import com.digitilius.editoriallab.api.mapper.ModelConnectionApiMapper;
import com.digitilius.editoriallab.service.ModelConnectionPutCommand;
import com.digitilius.editoriallab.service.ModelConnectionReadModel;
import com.digitilius.editoriallab.service.ModelConnectionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("editlab_ModelConnectionApiService")
public class ModelConnectionApiService {

    private final ModelConnectionService modelConnectionService;
    private final OfficeAccessService officeAccessService;
    private final ModelConnectionApiMapper mapper;

    public ModelConnectionApiService(
            ModelConnectionService modelConnectionService,
            OfficeAccessService officeAccessService,
            ModelConnectionApiMapper mapper) {
        this.modelConnectionService = modelConnectionService;
        this.officeAccessService = officeAccessService;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public com.digitilius.editoriallab.api.generated.model.ModelConnection getModelConnection(
            UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        ModelConnectionReadModel read = modelConnectionService.getCurrentForOffice(officeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND,
                        "Model connection not found"));
        return mapper.toApi(read);
    }

    @Transactional
    public com.digitilius.editoriallab.api.generated.model.ModelConnection putModelConnection(
            UUID userId, UUID officeId, ModelConnectionPut body) {
        officeAccessService.requireEditor(userId, officeId);
        ModelConnectionPutCommand command = mapper.toCommand(body);
        ModelConnectionReadModel read = modelConnectionService.putForOffice(officeId, command);
        return mapper.toApi(read);
    }
}