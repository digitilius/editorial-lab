// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.event.EntityChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * {@link TextVersion} rows are append-only: updates and deletes are rejected before commit on every save path.
 */
@Service("editlab_TextVersionImmutabilityService")
public class TextVersionImmutabilityService {

    @EventListener
    public void onTextVersionChanged(EntityChangedEvent<TextVersion> event) {
        if (event.getType() == EntityChangedEvent.Type.CREATED) {
            return;
        }
        throw new IllegalStateException("Text version cannot be modified or removed");
    }
}