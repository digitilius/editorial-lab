// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import java.util.Map;

/** Variables to set on the process when an external job completes successfully. */
public record ExternalJobResult(Map<String, String> variables) {

    public static final ExternalJobResult EMPTY = new ExternalJobResult(Map.of());

    public ExternalJobResult {
        variables = Map.copyOf(variables);
    }
}