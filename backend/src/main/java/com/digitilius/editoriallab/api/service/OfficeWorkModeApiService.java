// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.generated.model.OfficeWorkMode;
import com.digitilius.editoriallab.api.generated.model.OfficeWorkModePatch;
import com.digitilius.editoriallab.api.generated.model.WorkMode;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("editlab_OfficeWorkModeApiService")
public class OfficeWorkModeApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final EventLog eventLog;

    public OfficeWorkModeApiService(
            DataManager dataManager,
            OfficeAccessService officeAccessService,
            EventLog eventLog) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.eventLog = eventLog;
    }

    @Transactional
    public OfficeWorkMode patchWorkMode(UUID userId, UUID officeId, OfficeWorkModePatch body) {
        officeAccessService.requireEditor(userId, officeId);

        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        com.digitilius.editoriallab.entity.WorkMode entityMode =
                com.digitilius.editoriallab.entity.WorkMode.fromId(body.getWorkMode().getValue());
        office.setWorkMode(entityMode);
        office = dataManager.save(office);

        eventLog.append(
                EventType.SETTINGS_CHANGED,
                office,
                null,
                eventLog.resolveActor(officeId),
                "EditorialOffice",
                office.getId(),
                null);

        OfficeWorkMode model = new OfficeWorkMode(office.getId(), toApiWorkMode(office.getEffectiveWorkMode()));
        return model;
    }

    private static WorkMode toApiWorkMode(com.digitilius.editoriallab.entity.WorkMode mode) {
        return WorkMode.fromValue(mode.getId());
    }
}