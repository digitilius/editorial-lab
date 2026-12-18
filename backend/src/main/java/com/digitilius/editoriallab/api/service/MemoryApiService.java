// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.EditorialMemory;
import com.digitilius.editoriallab.api.mapper.MemoryApiMapper;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service("editlab_MemoryApiService")
public class MemoryApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final MemoryApiMapper memoryApiMapper;
    private final FetchPlan memoryFetchPlan;

    public MemoryApiService(
            DataManager dataManager,
            OfficeAccessService officeAccessService,
            MemoryApiMapper memoryApiMapper,
            FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.memoryApiMapper = memoryApiMapper;
        this.memoryFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.EditorialMemory.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("createdByMembership", membership -> membership
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .build();
    }

    @Transactional(readOnly = true)
    public List<EditorialMemory> listMemory(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        return dataManager.load(com.digitilius.editoriallab.entity.EditorialMemory.class)
                .query("select m from editlab_EditorialMemory m where m.office.id = :officeId "
                        + "order by m.createdDate desc, m.id desc")
                .parameter("officeId", officeId)
                .fetchPlan(memoryFetchPlan)
                .list()
                .stream()
                .map(memoryApiMapper::toEditorialMemory)
                .toList();
    }

    @Transactional
    public void deleteMemory(UUID userId, UUID officeId, UUID memoryId) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.EditorialMemory memory = dataManager
                .load(com.digitilius.editoriallab.entity.EditorialMemory.class)
                .id(memoryId)
                .optional()
                .orElseThrow(() -> notFound("Editorial memory not found"));
        if (memory.getOffice() == null || !officeId.equals(memory.getOffice().getId())) {
            throw notFound("Editorial memory not found");
        }
        dataManager.remove(memory);
    }

    private static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, message);
    }
}