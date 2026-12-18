// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum CheckRunStatus implements EnumClass<Integer> {

    QUEUED(10),
    RUNNING(20),
    DONE(30),
    FAILED(40),
    OUTDATED(50);

    private final Integer id;

    CheckRunStatus(Integer id) {
        this.id = id;
    }

    public Integer getId() {
        return id;
    }

    @Nullable
    public static CheckRunStatus fromId(Integer id) {
        for (CheckRunStatus at : CheckRunStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}