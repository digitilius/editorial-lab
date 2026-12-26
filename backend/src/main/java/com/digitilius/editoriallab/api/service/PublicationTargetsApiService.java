// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.PublicationTarget;
import com.digitilius.editoriallab.api.generated.model.PublicationTargetCreate;
import com.digitilius.editoriallab.api.mapper.PublicationTargetApiMapper;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.publication.PublicationTargetService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_PublicationTargetsApiService")
public class PublicationTargetsApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final PublicationTargetService publicationTargetService;
    private final PublicationTargetApiMapper mapper;

    public PublicationTargetsApiService(
            DataManager dataManager,
            OfficeAccessService officeAccessService,
            PublicationTargetService publicationTargetService,
            PublicationTargetApiMapper mapper) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.publicationTargetService = publicationTargetService;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<PublicationTarget> list(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        return dataManager.load(com.digitilius.editoriallab.entity.PublicationTarget.class)
                .query("select t from editlab_PublicationTarget t where t.office.id = :officeId "
                        + "order by t.targetKey")
                .parameter("officeId", officeId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .list()
                .stream()
                .map(mapper::toApi)
                .toList();
    }

    @Transactional
    public PublicationTarget create(UUID userId, UUID officeId, PublicationTargetCreate body) {
        officeAccessService.requireEditor(userId, officeId);
        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .id(officeId)
                .fetchPlan(FetchPlan.INSTANCE_NAME)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Office not found"));
        if (body.getAdapterType() == null) {
            throw validation("adapterType is required");
        }
        if (body.getTargetKey() == null || body.getTargetKey().isBlank()) {
            throw validation("targetKey is required");
        }
        if (body.getEndpoint() == null) {
            throw validation("endpoint is required");
        }
        Map<String, String> credentials = credentialsMap(body.getCredentials());
        com.digitilius.editoriallab.entity.PublicationTarget saved = publicationTargetService.create(
                office,
                body.getAdapterType().getValue(),
                body.getTargetKey(),
                body.getEndpoint().toString(),
                credentials);
        if (body.getActive() != null) {
            saved.setActive(body.getActive());
            saved = dataManager.save(saved);
        }
        com.digitilius.editoriallab.entity.PublicationTarget reloaded = dataManager.load(
                        com.digitilius.editoriallab.entity.PublicationTarget.class)
                .id(saved.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .one();
        return mapper.toApi(reloaded);
    }

    private static Map<String, String> credentialsMap(@Nullable Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, String> copy = new HashMap<>();
        raw.forEach((key, value) -> {
            if (value != null && !value.isBlank()) {
                copy.put(key, value);
            }
        });
        return copy;
    }

    private static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }

}