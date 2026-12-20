// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;

import java.util.Objects;

/**
 * Canonical JSON Schema text for structured LLM output. Parsing and validation helpers for the
 * gateway implementation are added in track 4.3; the public surface stays free of networknt types.
 */
public final class JsonSchema {

    private final String canonicalJson;

    public JsonSchema(String canonicalJson) {
        this.canonicalJson = Objects.requireNonNull(canonicalJson, "canonicalJson");
    }

    public String canonicalJson() {
        return canonicalJson;
    }

    Schema parse(SchemaRegistry registry) {
        return registry.getSchema(canonicalJson, InputFormat.JSON);
    }
}