// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class GenericProcessBpmnValidatorTest {

    private GenericProcessBpmnValidator validator;

    @BeforeEach
    void setUp() {
        validator = new GenericProcessBpmnValidator(new SecureBpmnXmlParser());
    }

    @Test
    void validMinimalCustomProcessPasses() {
        String xml =
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn"
                    id="defs" targetNamespace="http://example">
                  <process id="customFlow" isExecutable="true">
                    <startEvent id="start"/>
                  </process>
                </definitions>
                """;
        assertThat(validator.validate("customFlow", xml).errors()).isEmpty();
    }

    @Test
    void processIdMustMatchKey() {
        String xml =
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" id="defs" targetNamespace="http://example">
                  <process id="other" isExecutable="true"><startEvent id="start"/></process>
                </definitions>
                """;
        assertThat(validator.validate("customFlow", xml).errors())
                .anyMatch(i -> BpmnValidationCodes.V2.equals(i.code()));
    }

    @Test
    void externalWorkerRequiresTopic() {
        String xml =
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn" id="defs" targetNamespace="http://example">
                  <process id="customFlow" isExecutable="true">
                    <serviceTask id="st1" flowable:type="external-worker"/>
                    <startEvent id="start"/>
                  </process>
                </definitions>
                """;
        assertThat(validator.validate("customFlow", xml).errors())
                .anyMatch(i -> BpmnValidationCodes.V4.equals(i.code()));
    }
}