// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Single validation issue stored in {@code ProcessVersion.validationResult} JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BpmnValidationIssue(String code, String message, String elementId) {

    public static BpmnValidationIssue error(String code, String message) {
        return new BpmnValidationIssue(code, message, null);
    }

    public static BpmnValidationIssue error(String code, String message, String elementId) {
        return new BpmnValidationIssue(code, message, elementId);
    }

    public static BpmnValidationIssue warning(String code, String message, String elementId) {
        return new BpmnValidationIssue(code, message, elementId);
    }
}
