// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An external worker job acquired from {@code /external-job-api}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineExternalJob(
        String id,
        String elementId,
        String processInstanceId,
        @Nullable String executionId,
        @Nullable String tenantId,
        @Nullable Integer retries,
        @Nullable List<RestVariable> variables) {

    /** Parsed job variables as name → value (values as returned by Jackson, typically strings). */
    public Map<String, Object> variableMap() {
        if (variables == null || variables.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (RestVariable variable : variables) {
            map.put(variable.name(), variable.value());
        }
        return map;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RestVariable(String name, @Nullable String type, Object value) {
    }
}