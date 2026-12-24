// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.engine.LlmCheckExceptionMapper;
import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.llm.LlmCheckSchemaLoader;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageItem;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageLlmOutput;
import com.digitilius.editoriallab.checks.llm.RequirementsEvidenceQuote;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.LlmBlockContexts;
import com.digitilius.editoriallab.checks.support.LlmCheckInputs;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.ObjectMapper;

class Step413RequirementsCoverageCheckBlockTest {

    private static final String PROMPT = "check.requirements";
    private static final String REQ = "Упомянуть Kafka";
    private static final CallContext CALL_CTX = new CallContext(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "requirements.coverage", null, Purpose.CHECK, "corr");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private FakeLlmGateway llm;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final BlockResultValidator validator = new BlockResultValidator();
    private OfficeStyleguideService officeStyleguideService;
    private RequirementsCoverageCheckBlock block;
    private BlockContext ctx;

    @BeforeEach
    void setUp() {
        cancelled.set(false);
        llm = new FakeLlmGateway();
        officeStyleguideService = Mockito.mock(OfficeStyleguideService.class);
        Mockito.when(officeStyleguideService.renderCheckSuffix(Mockito.any())).thenReturn("");
        LlmCheckSupport support =
                new LlmCheckSupport(new LlmCheckExceptionMapper(), new LlmCheckSchemaLoader());
        block = new RequirementsCoverageCheckBlock(support, officeStyleguideService, objectMapper);
        ctx = LlmBlockContexts.create(llm, CALL_CTX, cancelled);
    }

    @Test
    void passesStyleguidePromptSuffixWhenPresent() throws Exception {
        Mockito.when(officeStyleguideService.renderCheckSuffix(Mockito.any()))
                .thenReturn(OfficeStyleguideService.CHECK_SUFFIX_HEADER + "\n## ReqStyle\nRules");
        llm.enqueueSuccess(PROMPT, new RequirementsCoverageLlmOutput(List.of()));
        block.run(input(List.of(para("b1", "Текст статьи.")), REQ), ctx);
        assertThat(llm.lastRequest().orElseThrow().promptSuffix()).contains("## ReqStyle");
    }

    @Test
    void metOnlyNoFindingsFullReport() throws Exception {
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(List.of(new RequirementsCoverageItem(
                        REQ, "met", List.of(new RequirementsEvidenceQuote("b1", "Kafka")), null))));
        CheckInput input = input(List.of(para("b1", "Мы используем Kafka.")));
        BlockResult result = block.run(input, ctx);
        assertThat(result.findings()).isEmpty();
        assertThat(result.report().get("total")).isEqualTo(1);
        assertThat(result.report().get("met")).isEqualTo(1);
        assertThat(result.metrics().get("findings")).isEqualTo(0);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(1);
    }

    @Test
    void partlyProducesMandatoryFindingWithAnchorsAndRequirementQuote() throws Exception {
        String text = "Kafka упомянут кратко.";
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(List.of(new RequirementsCoverageItem(
                        REQ, "partly", List.of(new RequirementsEvidenceQuote("b1", "Kafka")), "нужно больше"))));
        CheckInput input = input(List.of(para("b1", text)));
        BlockResult result = block.run(input, ctx);
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().type()).isEqualTo(FindingType.REQUIREMENT);
        assertThat(result.findings().getFirst().severity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(result.findings().getFirst().title()).isEqualTo("Требование выполнено частично");
        assertThat(result.findings().getFirst().requirementQuote()).isEqualTo(REQ);
        assertThat(result.findings().getFirst().anchors()).hasSize(1);
        var validated = validator.validate(result, input);
        assertThat(validated.findings().getFirst().placeNotFound()).isFalse();
    }

    @Test
    void notMetWithEmptyEvidenceKeepsFinding() throws Exception {
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(
                        List.of(new RequirementsCoverageItem(REQ, "not_met", List.of(), null))));
        CheckInput input = input(List.of(para("b1", "Текст без Kafka.")));
        BlockResult result = block.run(input, ctx);
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().anchors()).isEmpty();
        validator.validate(result, input);
    }

    @Test
    void unknownVerdictAndBlankRequirementDropped() throws Exception {
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(List.of(
                        new RequirementsCoverageItem("", "met", List.of(), null),
                        new RequirementsCoverageItem(REQ, "maybe", List.of(), null))));
        BlockResult result = block.run(input(List.of(para("b1", "Kafka"))), ctx);
        assertThat(result.report().get("total")).isEqualTo(0);
        assertThat(result.metrics().get("droppedFindings").intValue()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void unknownBlockIdEvidenceDroppedFindingKept() throws Exception {
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(List.of(new RequirementsCoverageItem(
                        REQ, "not_met", List.of(new RequirementsEvidenceQuote("missing", "x")), null))));
        BlockResult result = block.run(input(List.of(para("b1", "текст"))), ctx);
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().anchors()).isEmpty();
        assertThat(result.metrics().get("droppedFindings").intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void blankRequirementsSkipsBeforeLlm() {
        assertThatThrownBy(() -> block.run(input(List.of(para("b1", "текст")), null), ctx))
                .isInstanceOf(BlockSkipException.class);
        assertThat(llm.recordedCalls()).isEmpty();
    }

    @Test
    void emptyDocumentSkipsBeforeLlm() {
        List<TextBlock> blocks = List.of(new TextBlock("c", "codeBlock", ""), new TextBlock("e", "paragraph", "  "));
        assertThatThrownBy(() -> block.run(LlmCheckInputs.withRequirements(REQ, blocks, Set.of()), ctx))
                .isInstanceOf(BlockSkipException.class);
        assertThat(llm.recordedCalls()).isEmpty();
    }

    @Test
    void variablesAndAllBlocksInDocumentOrder() throws Exception {
        List<TextBlock> blocks =
                List.of(para("b1", "один"), new TextBlock("c", "codeBlock", "code();"), para("b3", "три"));
        llm.enqueueSuccess(PROMPT, new RequirementsCoverageLlmOutput(List.of()));
        block.run(LlmCheckInputs.withRequirements(REQ, blocks, Set.of("b2")), ctx);
        var vars = llm.lastRequest().orElseThrow().vars();
        assertThat(vars.get("requirements")).isEqualTo(REQ);
        String textJson = (String) vars.get("text");
        assertThat(textJson).doesNotContain("\n");
        assertThat(textJson).contains("b1", "c", "b3");
    }

    @Test
    void quoteNotInBlockPlaceNotFound() throws Exception {
        String text = "Короткий текст.";
        llm.enqueueSuccess(
                PROMPT,
                new RequirementsCoverageLlmOutput(List.of(new RequirementsCoverageItem(
                        REQ, "partly", List.of(new RequirementsEvidenceQuote("b1", "отсутствует")), null))));
        CheckInput input = input(List.of(para("b1", text)));
        BlockResult result = block.run(input, ctx);
        var validated = validator.validate(result, input);
        assertThat(validated.findings()).hasSize(1);
        assertThat(validated.findings().getFirst().placeNotFound()).isTrue();
    }

    @Test
    void connectionNotConfiguredFailsBlock() {
        llm.enqueueFailure(PROMPT, new LlmException("connectionNotConfigured", "none"));
        assertThatThrownBy(() -> block.run(input(List.of(para("b1", "текст"))), ctx))
                .isInstanceOf(CheckBlockException.class)
                .isNotInstanceOf(TransientCheckException.class)
                .hasMessageContaining("connection");
    }

    private static TextBlock para(String id, String text) {
        return new TextBlock(id, "paragraph", text);
    }

    private static CheckInput input(List<TextBlock> blocks) {
        return LlmCheckInputs.withRequirements(REQ, blocks, Set.of());
    }

    private static CheckInput input(List<TextBlock> blocks, String requirements) {
        return LlmCheckInputs.withRequirements(requirements, blocks, Set.of());
    }
}