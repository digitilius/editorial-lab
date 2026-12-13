// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

/**
 * Status of a work action: open while its engine task is active, done once the task is gone.
 */
public enum WorkActionStatus implements EnumClass<Integer> {

    OPEN(10),
    DONE(20);

    private final Integer id;

    WorkActionStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static WorkActionStatus fromId(Integer id) {
        for (WorkActionStatus at : WorkActionStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}
