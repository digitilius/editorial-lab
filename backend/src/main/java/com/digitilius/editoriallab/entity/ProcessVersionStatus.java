// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ProcessVersionStatus implements EnumClass<String> {

    DRAFT("draft"),
    VALIDATED("validated"),
    DEPLOYED("deployed"),
    RETIRED("retired");

    private final String id;

    ProcessVersionStatus(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static ProcessVersionStatus fromId(String id) {
        for (ProcessVersionStatus status : ProcessVersionStatus.values()) {
            if (status.getId().equals(id)) {
                return status;
            }
        }
        return null;
    }
}