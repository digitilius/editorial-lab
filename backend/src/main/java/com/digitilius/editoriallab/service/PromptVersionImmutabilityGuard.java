// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import io.jmix.core.DataManager;
import io.jmix.core.event.EntitySavingEvent;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Blocks changes to prompt version content fields after the version leaves draft status.
 */
@Component("editlab_PromptVersionImmutabilityGuard")
public class PromptVersionImmutabilityGuard {

    private final DataManager dataManager;

    public PromptVersionImmutabilityGuard(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @EventListener
    public void onPromptVersionSaving(EntitySavingEvent<PromptVersion> event) {
        if (event.isNewEntity()) {
            return;
        }
        PromptVersion entity = event.getEntity();
        UUID id = entity.getId();
        if (id == null) {
            return;
        }
        PromptVersion persisted = dataManager.load(PromptVersion.class).id(id).one();
        if (persisted.getStatus() == PromptStatus.DRAFT) {
            return;
        }
        if (!Objects.equals(normalize(entity.getText()), normalize(persisted.getText()))
                || !Objects.equals(normalize(entity.getModel()), normalize(persisted.getModel()))
                || !Objects.equals(normalize(entity.getParams()), normalize(persisted.getParams()))) {
            throw new CustomValidationException(
                    "Prompt version text, model, and params cannot be changed when status is "
                            + persisted.getStatus());
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value;
    }
}