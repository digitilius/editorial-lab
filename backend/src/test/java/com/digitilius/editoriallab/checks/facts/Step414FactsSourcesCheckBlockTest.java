// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.facts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.engine.LlmCheckExceptionMapper;
import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.llm.FactsInventoryClaim;
import com.digitilius.editoriallab.checks.llm.FactsInventoryLlmOutput;
import com.digitilius.editoriallab.checks.llm.FactsVerificationClaim;
import com.digitilius.editoriallab.checks.llm.FactsVerificationLlmOutput;
import com.digitilius.editoriallab.checks.llm.LlmCheckSchemaLoader;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.LlmBlockContexts;
import com.digitilius.editoriallab.checks.support.LlmCheckInputs;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

@SuppressWarnings("unchecked")
class Step414FactsSourcesCheckBlockTest {

    private static final String PROMPT_INVENTORY = "check.facts_inventory";
    private static final String PROMPT_VERIFICATION = "check.facts_sources";
    private static final UUID SOURCE_ID = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final CallContext CALL_CTX = new CallContext(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "facts.sources", null, Purpose.CHECK, "corr");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private FakeLlmGateway llm;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final BlockResultValidator validator = new BlockResultValidator();
    private FactsSourcesCheckBlock block;
    private BlockContext ctx;

    @BeforeEach
    void setUp() {
        cancelled.set(false);
        llm = new FakeLlmGateway();
        LlmCheckSupport support =
                new LlmCheckSupport(new LlmCheckExceptionMapper(), new LlmCheckSchemaLoader());
        block = new FactsSourcesCheckBlock(support, objectMapper);
        ctx = LlmBlockContexts.create(llm, CALL_CTX, cancelled);
    }

    @Test
    void emptySourcesInventoryOnlyOneLlmCall() throws Exception {
        enqueueInventory(oneClaim("b1", "42%", "42% роста"));
        BlockResult result = block.run(input(List.of(para("b1", "Рост 42% за год.")), List.of()), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(1);
        assertThat(result.report().get("inventoryOnly")).isEqualTo(true);
        assertThat(result.findings()).isEmpty();
        List<Map<String, Object>> claims = (List<Map<String, Object>>) result.report().get("claims");
        assertThat(claims.getFirst()).doesNotContainKey("status");
        assertThat(llm.recordedCalls()).hasSize(1);
        assertThat(llm.recordedCalls().getFirst().request().promptCode()).isEqualTo(PROMPT_INVENTORY);
    }

    @Test
    void blankSourceTextsInventoryOnly() throws Exception {
        enqueueInventory(oneClaim("b1", "Kafka", "Kafka используется"));
        SourceDocText blank = new SourceDocText(SOURCE_ID, "Title", "  ");
        BlockResult result = block.run(input(List.of(para("b1", "Kafka в проде.")), List.of(blank)), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(1);
        assertThat(result.report().get("inventoryOnly")).isEqualTo(true);
        assertThat(llm.recordedCalls()).hasSize(1);
    }

    @Test
    void noClaimsAfterDropsInventoryOnly() throws Exception {
        llm.enqueueSuccess(
                PROMPT_INVENTORY,
                new FactsInventoryLlmOutput(List.of(new FactsInventoryClaim("missing", "x", "c"))));
        BlockResult result = block.run(input(List.of(para("b1", "текст")), List.of()), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(1);
        assertThat(result.report().get("total")).isEqualTo(0);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void noArticleTextSkipsBeforeLlm() {
        List<TextBlock> blocks = List.of(new TextBlock("c", "codeBlock", ""), para("e", "  "));
        assertThatThrownBy(() -> block.run(input(blocks, List.of()), ctx))
                .isInstanceOf(BlockSkipException.class)
                .extracting(e -> ((BlockSkipException) e).blockStatus())
                .isEqualTo(BlockSkipException.SKIPPED_NO_INPUT);
        assertThat(llm.recordedCalls()).isEmpty();
    }

    @Test
    void twoCallFlowStatusesAndFindings() throws Exception {
        enqueueInventory(new FactsInventoryLlmOutput(List.of(
                new FactsInventoryClaim("b1", "100 млн", "Бюджет 100 млн"),
                new FactsInventoryClaim("b1", "в 2020", "Событие в 2020"),
                new FactsInventoryClaim("b1", "пять лет", "Срок пять лет"))));
        enqueueVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim("c1", "likely_false", SOURCE_ID.toString(), "другая цифра", "противоречие"),
                new FactsVerificationClaim("c2", "unverified", null, null, "нет данных"),
                new FactsVerificationClaim("c3", "confirmed_source", SOURCE_ID.toString(), "пять лет", "ок"))));
        BlockResult result = block.run(withSource(List.of(para("b1", "Бюджет 100 млн в 2020 на пять лет."))), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(2);
        assertThat(result.findings()).hasSize(2);
        assertThat(result.report().get("confirmed")).isEqualTo(1);
        assertThat(result.findings().get(0).type()).isEqualTo(FindingType.FACT);
        assertThat(result.findings().get(0).severity()).isEqualTo(FindingSeverity.MANDATORY);
        assertThat(result.findings().get(0).claimStatus()).isEqualTo(ClaimStatus.LIKELY_FALSE);
        assertThat(result.findings().get(0).title()).isEqualTo("Утверждение, скорее всего, неверно");
        assertThat(result.findings().get(1).severity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(result.findings().get(1).claimStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
        assertThat(result.findings().get(1).title()).isEqualTo("Не удалось подтвердить утверждение");
    }

    @Test
    void missingClaimInAnswerTreatedAsUnverified() throws Exception {
        enqueueInventory(new FactsInventoryLlmOutput(List.of(
                new FactsInventoryClaim("b1", "A", "c1"),
                new FactsInventoryClaim("b1", "B", "c2"))));
        enqueueVerification(
                new FactsVerificationLlmOutput(List.of(new FactsVerificationClaim("c1", "confirmed_source", null, "A", "ok"))));
        BlockResult result = block.run(withSource(List.of(para("b1", "A и B"))), ctx);
        List<Map<String, Object>> claims = (List<Map<String, Object>>) result.report().get("claims");
        assertThat(claims.get(1).get("status")).isEqualTo("unverified");
        assertThat(claims.get(1).get("explanation")).isEqualTo("Модель не вернула статус для этого утверждения.");
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().claimStatus()).isEqualTo(ClaimStatus.UNVERIFIED);
    }

    @Test
    void unknownClaimIdInAnswerDropped() throws Exception {
        enqueueInventory(oneClaim("b1", "q", "c"));
        enqueueVerification(new FactsVerificationLlmOutput(
                List.of(new FactsVerificationClaim("c1", "unverified", null, null, "x"), new FactsVerificationClaim("cx", "unverified", null, null, "y"))));
        BlockResult result = block.run(withSource(List.of(para("b1", "q"))), ctx);
        assertThat(result.report().get("total")).isEqualTo(1);
        assertThat(result.metrics().get("droppedFindings").intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void unknownSourceIdCleared() throws Exception {
        UUID other = UUID.fromString("00000000-0000-0000-0000-000000000099");
        enqueueInventory(oneClaim("b1", "q", "c"));
        enqueueVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim("c1", "likely_false", other.toString(), "s", "e"))));
        BlockResult result = block.run(withSource(List.of(para("b1", "q"))), ctx);
        assertThat(result.findings().getFirst().sources()).isEmpty();
        List<Map<String, Object>> claims = (List<Map<String, Object>>) result.report().get("claims");
        assertThat(claims.getFirst()).doesNotContainKey("sourceId");
    }

    @Test
    void unknownBlockIdInventoryClaimDropped() throws Exception {
        llm.enqueueSuccess(
                PROMPT_INVENTORY,
                new FactsInventoryLlmOutput(List.of(new FactsInventoryClaim("gone", "q", "c"))));
        BlockResult result = block.run(input(List.of(para("b1", "текст")), List.of()), ctx);
        assertThat(result.report().get("total")).isEqualTo(0);
        assertThat(result.metrics().get("droppedFindings").intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void verificationVarsContainClaimsAndSources() throws Exception {
        enqueueInventory(oneClaim("b1", "q", "c"));
        enqueueVerification(new FactsVerificationLlmOutput(List.of()));
        block.run(withSource(List.of(para("b1", "q"))), ctx);
        var vars = llm.recordedCalls().get(1).request().vars();
        String claimsJson = (String) vars.get("claims");
        String sourcesJson = (String) vars.get("sources");
        assertThat(claimsJson).contains("\"c1\"").doesNotContain("\n");
        assertThat(sourcesJson).contains(SOURCE_ID.toString()).doesNotContain("\n");
    }

    @Test
    void connectionNotConfiguredFailsBlock() {
        llm.enqueueFailure(PROMPT_INVENTORY, new LlmException("connectionNotConfigured", "none"));
        assertThatThrownBy(() -> block.run(withSource(List.of(para("b1", "текст"))), ctx))
                .isInstanceOf(CheckBlockException.class)
                .isNotInstanceOf(TransientCheckException.class)
                .hasMessageContaining("connection");
    }

    @Test
    void findingsValidateWithBlockResultValidator() throws Exception {
        enqueueInventory(oneClaim("b1", "Kafka", "c"));
        enqueueVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim("c1", "likely_false", SOURCE_ID.toString(), "snippet", "why"))));
        CheckInput checkInput = withSource(List.of(para("b1", "Мы используем Kafka.")));
        BlockResult result = block.run(checkInput, ctx);
        var validated = validator.validate(result, checkInput);
        assertThat(validated.findings().getFirst().draft().requirementQuote()).isNull();
        assertThat(validated.findings().getFirst().draft().sources()).hasSize(1);
        assertThat(validated.findings().getFirst().draft().sources().getFirst().kind()).isEqualTo(SourceKind.ARTICLE);
        assertThat(validated.findings().getFirst().draft().sources().getFirst().sourceDocumentId()).isEqualTo(SOURCE_ID);
    }

    @Test
    void quoteNotInBlockPlaceNotFound() throws Exception {
        enqueueInventory(oneClaim("b1", "отсутствует", "c"));
        enqueueVerification(new FactsVerificationLlmOutput(List.of(
                new FactsVerificationClaim("c1", "unverified", null, null, "x"))));
        CheckInput checkInput = withSource(List.of(para("b1", "Короткий текст.")));
        BlockResult result = block.run(checkInput, ctx);
        var validated = validator.validate(result, checkInput);
        assertThat(validated.findings().getFirst().placeNotFound()).isTrue();
    }

    private static FactsInventoryLlmOutput oneClaim(String blockId, String quote, String claim) {
        return new FactsInventoryLlmOutput(List.of(new FactsInventoryClaim(blockId, quote, claim)));
    }

    private void enqueueInventory(FactsInventoryLlmOutput output) {
        llm.enqueueSuccess(PROMPT_INVENTORY, output);
    }

    private void enqueueVerification(FactsVerificationLlmOutput output) {
        llm.enqueueSuccess(PROMPT_VERIFICATION, output);
    }

    private static TextBlock para(String id, String text) {
        return new TextBlock(id, "paragraph", text);
    }

    private static CheckInput input(List<TextBlock> blocks, List<SourceDocText> sources) {
        return LlmCheckInputs.withSources(blocks, sources, Set.of());
    }

    private static CheckInput withSource(List<TextBlock> blocks) {
        return LlmCheckInputs.withSources(
                blocks, List.of(new SourceDocText(SOURCE_ID, "Источник", "Текст источника для проверки.")), Set.of());
    }
}