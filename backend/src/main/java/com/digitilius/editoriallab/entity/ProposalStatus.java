// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.datatype.EnumClass;
import org.springframework.lang.Nullable;

public enum ProposalStatus implements EnumClass<String> {

    OPEN("open"),
    ACCEPTED("accepted"),
    REJECTED("rejected");

    private final String id;

    ProposalStatus(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    @Nullable
    public static ProposalStatus fromId(String id) {
        for (ProposalStatus at : ProposalStatus.values()) {
            if (at.getId().equals(id)) {
                return at;
            }
        }
        return null;
    }
}