// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum StartFlow implements EnumClass<String> {

    CHECK_TEXT("CHECK_TEXT"),
    WRITER("WRITER"),
    DEMO("DEMO");

    private final String id;

    StartFlow(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public static StartFlow fromId(String id) {
        if (id == null) {
            return null;
        }
        for (StartFlow flow : values()) {
            if (flow.id.equals(id)) {
                return flow;
            }
        }
        return null;
    }
}