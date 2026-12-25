// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TranslationCycleBpmnValidatorTest {

    private TranslationCycleBpmnValidator validator;
    private String goldenXml;

    @BeforeEach
    void setUp() throws IOException {
        validator = new TranslationCycleBpmnValidator(new SecureBpmnXmlParser());
        goldenXml = new String(
                getClass().getClassLoader().getResourceAsStream("process/bpms-translation.bpmn").readAllBytes(),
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
    void wrongDraftTopicFails() {
        String mutated = goldenXml.replace("flowable:topic=\"translation.draft\"", "flowable:topic=\"wrong\"");
        assertThat(validator.validate(mutated).errors())
                .anyMatch(i -> BpmnValidationCodes.V4.equals(i.code()) && "stDraft".equals(i.elementId()));
    }
}