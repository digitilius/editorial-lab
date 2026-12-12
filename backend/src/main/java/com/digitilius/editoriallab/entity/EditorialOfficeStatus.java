// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum EditorialOfficeStatus implements EnumClass<Integer> {

    ACTIVE(10),
    SUSPENDED(20);

    private final Integer id;

    EditorialOfficeStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static EditorialOfficeStatus fromId(Integer id) {
        for (EditorialOfficeStatus at : EditorialOfficeStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
