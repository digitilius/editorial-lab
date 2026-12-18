// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum FindingStatus implements EnumClass<Integer> {

    OPEN(10),
    IN_PROGRESS(20),
    ACCEPTED(30),
    REJECTED(40),
    WITHDRAWN(50),
    OUTDATED(60);

    private final Integer id;

    FindingStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static FindingStatus fromId(Integer id) {
        for (FindingStatus at : FindingStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }

    public boolean isOpen() {
        return this == OPEN || this == IN_PROGRESS;
    }

    public boolean isResolved() {
        return this == ACCEPTED || this == REJECTED || this == WITHDRAWN;
    }
}