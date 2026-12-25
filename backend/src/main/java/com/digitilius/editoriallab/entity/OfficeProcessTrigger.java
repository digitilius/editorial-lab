// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum OfficeProcessTrigger implements EnumClass<String> {

    MANUAL("MANUAL"),
    SCHEDULED("SCHEDULED");

    private final String id;

    OfficeProcessTrigger(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static OfficeProcessTrigger fromId(String id) {
        if (id == null) {
            return null;
        }
        for (OfficeProcessTrigger trigger : values()) {
            if (trigger.id.equals(id)) {
                return trigger;
            }
        }
        return null;
    }
}