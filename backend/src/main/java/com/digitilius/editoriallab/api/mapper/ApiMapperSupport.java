// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.FindingSeverity;
import org.springframework.lang.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public final class ApiMapperSupport {

    private ApiMapperSupport() {
    }

    @Nullable
    public static String serializeEnabledChecks(@Nullable List<String> checks) {
        if (checks == null || checks.isEmpty()) {
            return null;
        }
        return checks.stream()
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.joining(","));
    }

    public static List<String> parseEnabledChecks(@Nullable String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    public static void validateEnabledChecks(List<String> checks) {
        for (String check : checks) {
            if (CheckType.fromId(check) == null) {
                throw new IllegalArgumentException("Unknown check type: " + check);
            }
        }
    }

    @Nullable
    public static String serializeApiCheckTypes(
            List<com.digitilius.editoriallab.api.generated.model.CheckType> checks) {
        if (checks == null || checks.isEmpty()) {
            return null;
        }
        return checks.stream()
                .map(com.digitilius.editoriallab.api.generated.model.CheckType::getValue)
                .collect(Collectors.joining(","));
    }

    public static void validateApiCheckTypes(
            List<com.digitilius.editoriallab.api.generated.model.CheckType> checks) {
        for (com.digitilius.editoriallab.api.generated.model.CheckType check : checks) {
            if (CheckType.fromId(check.getValue()) == null) {
                throw new IllegalArgumentException("Unknown check type: " + check.getValue());
            }
        }
    }

    @Nullable
    public static String serializeVariants(@Nullable List<String> variants) {
        if (variants == null || variants.isEmpty()) {
            return null;
        }
        return String.join("\n", variants);
    }

    public static List<String> parseVariants(@Nullable String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split("\n"))
                .filter(value -> !value.isBlank())
                .toList();
    }

    @Nullable
    public static String severityToApi(@Nullable FindingSeverity severity) {
        if (severity == null) {
            return null;
        }
        return switch (severity) {
            case MANDATORY -> "mandatory";
            case ADVISORY -> "advisory";
        };
    }

    @Nullable
    public static FindingSeverity severityFromApi(@Nullable String value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case "mandatory" -> FindingSeverity.MANDATORY;
            case "advisory" -> FindingSeverity.ADVISORY;
            default -> throw new IllegalArgumentException("Unknown severity: " + value);
        };
    }
}