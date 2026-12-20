// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.security.AdminPrincipalAccess;
import io.jmix.core.UnconstrainedDataManager;
import io.jmix.core.event.EntitySavingEvent;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Only administrators (or the system user) may toggle {@link OfficeSettings#getLlmTraceEnabled()}.
 */
@Component("editlab_OfficeSettingsLlmTraceEnabledGuard")
public class OfficeSettingsLlmTraceEnabledGuard {

    private final UnconstrainedDataManager dataManager;
    private final AdminPrincipalAccess adminPrincipalAccess;

    public OfficeSettingsLlmTraceEnabledGuard(
            UnconstrainedDataManager dataManager, AdminPrincipalAccess adminPrincipalAccess) {
        this.dataManager = dataManager;
        this.adminPrincipalAccess = adminPrincipalAccess;
    }

    @EventListener
    public void onOfficeSettingsSaving(EntitySavingEvent<OfficeSettings> event) {
        if (event.isNewEntity()) {
            return;
        }
        if (adminPrincipalAccess.isAdminOrSystem()) {
            return;
        }
        OfficeSettings entity = event.getEntity();
        UUID id = entity.getId();
        if (id == null) {
            return;
        }
        OfficeSettings persisted = dataManager.load(OfficeSettings.class).id(id).one();
        Boolean previous = persisted.getLlmTraceEnabled();
        Boolean next = entity.getLlmTraceEnabled();
        if (!Objects.equals(previous, next)) {
            throw new CustomValidationException("Only administrators may change LLM trace settings");
        }
    }
}