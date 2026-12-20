// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.ModelConnection;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;

import java.util.UUID;

/** Host binding plus resolved add-on connection snapshot for one gateway call. */
public record ResolvedConnection(ModelConnection modelConnection, LlmConnectionSnapshot snapshot, boolean ownKey) {

    public UUID llmConnectionId() {
        return snapshot != null ? snapshot.id() : null;
    }
}