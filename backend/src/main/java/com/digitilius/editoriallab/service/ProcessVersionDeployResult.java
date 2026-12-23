// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

public record ProcessVersionDeployResult(
        UUID versionId,
        int versionNo,
        String deploymentName,
        List<OfficeDeployOutcome> offices,
        boolean dbUpdated,
        boolean noActiveOffices) {

    public record OfficeDeployOutcome(
            UUID officeId,
            @Nullable String officeName,
            OfficeDeployStatus outcome,
            @Nullable String message) {
    }

    public enum OfficeDeployStatus {
        DEPLOYED,
        ALREADY_PRESENT,
        FAILED
    }
}
