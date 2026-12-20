// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Purpose;

import java.util.UUID;

/** Selects the {@link com.digitilius.editoriallab.entity.ModelConnection} used for a gateway call. */
public interface ConnectionResolver {

    /**
     * Resolves connection for the office and purpose. {@code hint} is accepted for API symmetry;
     * connection choice does not depend on it until later tracks.
     */
    ResolvedConnection resolve(UUID officeId, Purpose purpose, ModelHint hint) throws LlmException;
}