// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GlossaryTermApprovalBpmnValidatorTest {

    private GlossaryTermApprovalBpmnValidator validator;
    private String goldenXml;

    @BeforeEach
    void setUp() throws IOException {
        validator = new GlossaryTermApprovalBpmnValidator(new SecureBpmnXmlParser());
        goldenXml = new String(
                getClass()
                        .getClassLoader()
                        .getResourceAsStream("process/glossary-term-approval.bpmn")
                        .readAllBytes(),
                StandardCharsets.UTF_8);
    }

    @Test
    void contractBpmnPasses() {
        assertThat(validator.validate(goldenXml).errors()).isEmpty();
    }

    @Test
    void wrongProcessIdFails() {
        assertThat(validator.validate(BpmnXmlMutator.wrongProcessId(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V2.equals(i.code()));
    }

    @Test
    void missingStApplyFails() {
        assertThat(validator.validate(BpmnXmlMutator.removeServiceTask(goldenXml, "stApply")).errors())
                .anyMatch(i -> BpmnValidationCodes.V3.equals(i.code()) && "stApply".equals(i.elementId()));
    }
}