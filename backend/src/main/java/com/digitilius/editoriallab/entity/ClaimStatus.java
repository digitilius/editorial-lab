// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ClaimStatus implements EnumClass<Integer> {

    LIKELY_FALSE(10),
    UNVERIFIED(20),
    CONFIRMED_WEB(30),
    CONFIRMED_SOURCE(40);

    private final Integer id;

    ClaimStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static ClaimStatus fromId(Integer id) {
        for (ClaimStatus at : ClaimStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}