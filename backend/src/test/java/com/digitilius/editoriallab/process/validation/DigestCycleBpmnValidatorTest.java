// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class DigestCycleBpmnValidatorTest {

    private DigestCycleBpmnValidator validator;
    private String goldenXml;

    @BeforeEach
    void setUp() throws IOException {
        validator = new DigestCycleBpmnValidator(new SecureBpmnXmlParser());
        goldenXml = new String(
                getClass().getClassLoader().getResourceAsStream("process/bpms-digest.bpmn").readAllBytes(),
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
    void wrongCollectTopicFails() {
        String mutated = goldenXml.replace("flowable:topic=\"digest.collect\"", "flowable:topic=\"wrong.topic\"");
        assertThat(validator.validate(mutated).errors())
                .anyMatch(i -> BpmnValidationCodes.V4.equals(i.code()) && "stCollect".equals(i.elementId()));
    }

    @Test
    void missingStCollectFails() {
        assertThat(validator.validate(BpmnXmlMutator.removeServiceTask(goldenXml, "stCollect")).errors())
                .anyMatch(i -> BpmnValidationCodes.V3.equals(i.code()) && "stCollect".equals(i.elementId()));
    }
}