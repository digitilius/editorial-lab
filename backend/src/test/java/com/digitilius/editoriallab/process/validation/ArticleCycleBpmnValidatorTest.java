// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

import com.digitilius.editoriallab.process.ArticleCycleProcess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleCycleBpmnValidatorTest {

    private ArticleCycleBpmnValidator validator;
    private String goldenXml;

    @BeforeEach
    void setUp() throws IOException {
        validator = new ArticleCycleBpmnValidator(new SecureBpmnXmlParser());
        goldenXml =
                new String(
                        ArticleCycleBpmnValidatorTest.class
                                .getClassLoader()
                                .getResourceAsStream(ArticleCycleProcess.RESOURCE)
                                .readAllBytes(),
                        StandardCharsets.UTF_8);
    }

    @Test
    void goldenClasspathBpmnHasNoErrors() {
        BpmnValidationResult result = validator.validate(goldenXml);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void v1_blankAndMalformedXml() {
        assertThat(validator.validate(null).errors()).anyMatch(i -> BpmnValidationCodes.V1.equals(i.code()));
        assertThat(validator.validate("   ").errors()).anyMatch(i -> BpmnValidationCodes.V1.equals(i.code()));
        assertThat(validator.validate("<not-xml").errors()).anyMatch(i -> BpmnValidationCodes.V1.equals(i.code()));
    }

    @Test
    void v2_wrongProcessAndExtraExecutable() {
        assertThat(validator.validate(BpmnXmlMutator.wrongProcessId(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V2.equals(i.code()));
        assertThat(validator.validate(BpmnXmlMutator.addSecondExecutableProcess(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V2.equals(i.code()));
    }

    @Test
    void v3_missingDuplicateAndWrongType() {
        assertThat(validator.validate(BpmnXmlMutator.removeUserTask(goldenXml, "tWriter")).errors())
                .anyMatch(i -> BpmnValidationCodes.V3.equals(i.code()) && "tWriter".equals(i.elementId()));
        assertThat(validator.validate(BpmnXmlMutator.duplicateUserTaskOpening(goldenXml, "tWriter")).errors())
                .anyMatch(i -> BpmnValidationCodes.V3.equals(i.code()) && "tWriter".equals(i.elementId()));
    }

    @Test
    void v4_externalWorkerTopics() {
        assertThat(validator.validate(BpmnXmlMutator.wrongWaveTopic(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V4.equals(i.code()) && "stWave1".equals(i.elementId()));
        assertThat(validator.validate(BpmnXmlMutator.addExtraExternalWorker(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V4.equals(i.code()) && "stExtra".equals(i.elementId()));
    }

    @Test
    void v5_userTaskAssignments() {
        assertThat(validator.validate(BpmnXmlMutator.wrongReviewAssignee(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V5.equals(i.code()) && "tReview".equals(i.elementId()));
        assertThat(validator.validate(BpmnXmlMutator.addCandidateUsers(goldenXml, "tDraft")).errors())
                .anyMatch(i -> BpmnValidationCodes.V5.equals(i.code()) && "tDraft".equals(i.elementId()));
    }

    @Test
    void v6_forbiddenConstructButNotDocumentationText() {
        assertThat(validator.validate(BpmnXmlMutator.addDelegateExpression(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V6.equals(i.code()));

        String withDoc =
                goldenXml.replace(
                        "нет delegateExpression",
                        "нет delegateExpression и других");
        assertThat(validator.validate(withDoc).errors())
                .noneMatch(i -> BpmnValidationCodes.V6.equals(i.code()));
    }

    @Test
    void v7_messagesAndBoundaryAttachment() {
        assertThat(validator.validate(BpmnXmlMutator.wrongCatchMessage(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V7.equals(i.code()) && "catchRuns1".equals(i.elementId()));
        assertThat(validator.validate(BpmnXmlMutator.attachBoundaryToWriter(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V7.equals(i.code()) && "bRej".equals(i.elementId()));
    }

    @Test
    void v8_writerGateway() {
        assertThat(validator.validate(BpmnXmlMutator.wrongGatewayDefault(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V8.equals(i.code()) && "gwWriter".equals(i.elementId()));
        assertThat(validator.validate(BpmnXmlMutator.wrongWriterCondition(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V8.equals(i.code()) && "fWriterYes".equals(i.elementId()));
    }

    @Test
    void v9_timerDuration() {
        assertThat(validator.validate(BpmnXmlMutator.removeWaveTimeout(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.V9.equals(i.code()) && "timer1".equals(i.elementId()));
    }

    @Test
    void warnings_diExecutorAndPool() {
        BpmnValidationResult missingShape =
                validator.validate(BpmnXmlMutator.removeBpmnShape(goldenXml, "tWriter"));
        assertThat(missingShape.warnings())
                .anyMatch(
                        i ->
                                BpmnValidationCodes.DI_MISSING_SHAPE.equals(i.code())
                                        && "tWriter".equals(i.elementId()));

        assertThat(validator.validate(BpmnXmlMutator.mismatchExecutorOnDraft(goldenXml)).warnings())
                .anyMatch(i -> BpmnValidationCodes.EDITLAB_EXECUTOR_MISMATCH.equals(i.code()));

        assertThat(validator.validate(BpmnXmlMutator.unknownExecutor(goldenXml)).warnings())
                .anyMatch(i -> BpmnValidationCodes.EDITLAB_UNKNOWN_EXECUTOR.equals(i.code()));
    }

    @Test
    void size_limit() {
        assertThat(validator.validate(BpmnXmlMutator.oversized(goldenXml)).errors())
                .anyMatch(i -> BpmnValidationCodes.SIZE.equals(i.code()));
    }

    @Test
    void jsonShapeOmitsNullElementId() {
        String json = validator.validate("not xml").toJson();
        assertThat(json).contains("\"errors\"");
        assertThat(json).doesNotContain("elementId");
    }
}
