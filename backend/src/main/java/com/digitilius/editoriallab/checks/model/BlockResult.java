// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Output of a single check block run. */
public record BlockResult(
        List<FindingDraft> findings, Map<String, Object> report, Map<String, Number> metrics) {

    public BlockResult {
        findings = findings == null ? List.of() : List.copyOf(findings);
        report = copyMap(report);
        metrics = copyMetrics(metrics);
    }

    private static Map<String, Object> copyMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static Map<String, Number> copyMetrics(Map<String, Number> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}