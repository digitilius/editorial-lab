// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.AuthorKind;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

public record VersionDiffResult(UUID from, UUID to, List<BlockChange> blocks) {

    public record BlockChange(String blockId, Change change, @Nullable AuthorKind authorKind) {}

    public enum Change {
        ADDED("added"),
        REMOVED("removed"),
        CHANGED("changed"),
        UNCHANGED("unchanged");

        private final String id;

        Change(String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }
}