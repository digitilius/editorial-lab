// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * BPMN validation outcome for the admin editor and deploy path (7.8/7.9 set {@code ProcessVersion} status
 * when persisting).
 */
public record BpmnValidationResult(List<BpmnValidationIssue> errors, List<BpmnValidationIssue> warnings) {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public static BpmnValidationResult empty() {
        return new BpmnValidationResult(List.of(), List.of());
    }

    public static BpmnValidationResult singleError(String code, String message) {
        return new BpmnValidationResult(List.of(BpmnValidationIssue.error(code, message)), List.of());
    }

    public boolean hasErrors() {
        return errors != null && !errors.isEmpty();
    }

    public String toJson() {
        try {
            return OBJECT_MAPPER.writeValueAsString(this);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize BPMN validation result", e);
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final List<BpmnValidationIssue> errors = new ArrayList<>();
        private final List<BpmnValidationIssue> warnings = new ArrayList<>();

        public Builder addError(BpmnValidationIssue issue) {
            errors.add(issue);
            return this;
        }

        public Builder addWarning(BpmnValidationIssue issue) {
            warnings.add(issue);
            return this;
        }

        public BpmnValidationResult build() {
            return new BpmnValidationResult(List.copyOf(errors), List.copyOf(warnings));
        }
    }
}
