// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum AnchorStatus implements EnumClass<Integer> {

    EXACT(10),
    RELOCATED(20),
    LOST(30);

    private final Integer id;

    AnchorStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static AnchorStatus fromId(Integer id) {
        for (AnchorStatus at : AnchorStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}