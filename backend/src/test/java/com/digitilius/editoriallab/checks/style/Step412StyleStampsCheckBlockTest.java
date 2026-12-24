// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.digitilius.editoriallab.checks.engine.BlockResultValidator;
import com.digitilius.editoriallab.checks.engine.LlmCheckExceptionMapper;
import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.llm.LlmCheckSchemaLoader;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.llm.StyleStampItem;
import com.digitilius.editoriallab.checks.llm.StyleStampsLlmOutput;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.LlmBlockContexts;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.ObjectMapper;

class Step412StyleStampsCheckBlockTest {

    private static final String PROMPT = "check.style_stamps";
    private static final CallContext CALL_CTX =
            new CallContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "style.stamps", null, Purpose.CHECK, "corr");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final StyleStampsCatalog catalog = new StyleStampsCatalog();
    private FakeLlmGateway llm;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final BlockResultValidator validator = new BlockResultValidator();
    private OfficeStyleguideService officeStyleguideService;
    private StyleStampsCheckBlock block;
    private BlockContext ctx;

    @BeforeEach
    void setUp() {
        cancelled.set(false);
        llm = new FakeLlmGateway();
        officeStyleguideService = Mockito.mock(OfficeStyleguideService.class);
        Mockito.when(officeStyleguideService.renderCheckSuffix(Mockito.any())).thenReturn("");
        StyleStampsProperties properties = new StyleStampsProperties();
        LlmCheckSupport support =
                new LlmCheckSupport(new LlmCheckExceptionMapper(), new LlmCheckSchemaLoader());
        block = new StyleStampsCheckBlock(properties, catalog, support, officeStyleguideService, objectMapper);
        ctx = LlmBlockContexts.create(llm, CALL_CTX, cancelled);
    }

    private StyleStampsCheckBlock blockWith(StyleStampsProperties properties) {
        LlmCheckSupport support =
                new LlmCheckSupport(new LlmCheckExceptionMapper(), new LlmCheckSchemaLoader());
        return new StyleStampsCheckBlock(properties, catalog, support, officeStyleguideService, objectMapper);
    }

    @Test
    void passesStyleguidePromptSuffixWhenAttached() throws Exception {
        Mockito.when(officeStyleguideService.renderCheckSuffix(Mockito.any()))
                .thenReturn(OfficeStyleguideService.CHECK_SUFFIX_HEADER + "\n## Marker\nTone");
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        block.run(input(List.of(para("b1", "text")), Set.of()), ctx);
        assertThat(llm.lastRequest().orElseThrow().promptSuffix()).contains("## Marker");
    }

    @Test
    void emptySuffixWhenNoStyleguides() throws Exception {
        Mockito.when(officeStyleguideService.renderCheckSuffix(Mockito.any())).thenReturn("");
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        block.run(input(List.of(para("b1", "text")), Set.of()), ctx);
        String suffix = llm.lastRequest().orElseThrow().promptSuffix();
        assertThat(suffix == null || suffix.isBlank()).isTrue();
    }

    @Test
    void producesFindingWithExactAnchor() throws Exception {
        String text = "В версии появился KRaft.";
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of(new StyleStampItem("b1", "KRaft", "expl", null))));
        BlockResult result = block.run(input(List.of(para("b1", text)), Set.of()), ctx);
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().getFirst().title()).isEqualTo("Стилистический штамп");
        var validated = validator.validate(result, input(List.of(para("b1", text)), Set.of()));
        assertThat(validated.findings().getFirst().placeNotFound()).isFalse();
    }

    @Test
    void quoteNotInBlockPlaceNotFound() throws Exception {
        String text = "Короткий текст.";
        llm.enqueueSuccess(
                PROMPT, new StyleStampsLlmOutput(List.of(new StyleStampItem("b1", "отсутствует", "expl", null))));
        BlockResult result = block.run(input(List.of(para("b1", text)), Set.of()), ctx);
        var validated = validator.validate(result, input(List.of(para("b1", text)), Set.of()));
        assertThat(validated.findings()).hasSize(1);
        assertThat(validated.findings().getFirst().placeNotFound()).isTrue();
    }

    @Test
    void batchesByCharBudgetAndCompactBlocksJson() throws Exception {
        StyleStampsProperties properties = new StyleStampsProperties();
        properties.setMaxBatchChars(12);
        StyleStampsCheckBlock batched = blockWith(properties);
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        List<TextBlock> blocks = List.of(para("b1", "123456"), para("b2", "789012"), para("b3", "345678"));
        BlockResult result = batched.run(input(blocks, Set.of()), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(2);
        assertThat(result.report().get("batches")).isEqualTo(2);
        String blocksJson = (String) llm.recordedCalls().getFirst().request().vars().get("blocks");
        assertThat(blocksJson).doesNotContain("\n").doesNotContain("b3");
    }

    @Test
    void oversizeBlockSingleBatch() throws Exception {
        String big = "x".repeat(7000);
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        BlockResult result = block.run(input(List.of(para("b1", big)), Set.of()), ctx);
        assertThat(result.metrics().get("llmCalls")).isEqualTo(1);
    }

    @Test
    void changedBlocksOnlySendsSubset() throws Exception {
        List<TextBlock> blocks = List.of(para("b1", "один"), para("b2", "два"), para("b3", "три"));
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        block.run(input(blocks, Set.of("b2")), ctx);
        String blocksJson = (String) llm.lastRequest().orElseThrow().vars().get("blocks");
        assertThat(blocksJson).contains("b2").doesNotContain("b1").doesNotContain("b3");
    }

    @Test
    void dropsFindingsForUnchangedOrUnknownBlocks() throws Exception {
        List<TextBlock> blocks = List.of(para("b1", "текст один"), para("b2", "текст два"));
        llm.enqueueSuccess(
                PROMPT,
                new StyleStampsLlmOutput(List.of(
                        new StyleStampItem("b2", "текст два", "unchanged", null),
                        new StyleStampItem("missing", "x", "unknown", null))));
        BlockResult result = block.run(input(blocks, Set.of("b1")), ctx);
        assertThat(result.findings()).isEmpty();
        assertThat(result.metrics().get("droppedFindings").intValue()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void skipsBlankAndCodeBlocks() throws Exception {
        List<TextBlock> blocks =
                List.of(new TextBlock("c", "codeBlock", "code();"), new TextBlock("e", "paragraph", "  "), para("p", "проза"));
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        block.run(input(blocks, Set.of()), ctx);
        String blocksJson = (String) llm.lastRequest().orElseThrow().vars().get("blocks");
        assertThat(blocksJson)
                .isEqualTo(objectMapper.writeValueAsString(List.of(Map.of("blockId", "p", "text", "проза"))));
    }

    @Test
    void stampHintsMetric() throws Exception {
        String text = "Мы живём в современном мире и пишем статьи.";
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        BlockResult result = block.run(input(List.of(para("b1", text)), Set.of()), ctx);
        assertThat(result.metrics().get("stampHints").intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void cancelledBetweenBatches() {
        StyleStampsProperties properties = new StyleStampsProperties();
        properties.setMaxBatchChars(5);
        StyleStampsCheckBlock batched = blockWith(properties);
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        BlockContext cancelAfterFirstCall = cancelAfterFirstLlmCall(ctx);
        List<TextBlock> blocks = List.of(para("b1", "aaaaa"), para("b2", "bbbbb"));
        assertThatThrownBy(() -> batched.run(input(blocks, Set.of()), cancelAfterFirstCall))
                .isInstanceOf(CheckBlockException.class)
                .hasMessageContaining("cancelled");
        assertThat(llm.recordedCalls()).hasSize(1);
    }

    @Test
    void connectionNotConfiguredFailsBlock() {
        llm.enqueueFailure(PROMPT, new LlmException("connectionNotConfigured", "none"));
        assertThatThrownBy(() -> block.run(input(List.of(para("b1", "текст")), Set.of()), ctx))
                .isInstanceOf(CheckBlockException.class)
                .isNotInstanceOf(TransientCheckException.class)
                .hasMessageContaining("connection");
    }

    @Test
    void noCandidatesOnFullRunSkippedOrPartialSuccess() throws Exception {
        List<TextBlock> onlyCode = List.of(new TextBlock("c", "codeBlock", "x();"));
        assertThatThrownBy(() -> block.run(input(onlyCode, Set.of()), ctx))
                .isInstanceOf(BlockSkipException.class)
                .extracting(e -> ((BlockSkipException) e).blockStatus())
                .isEqualTo(BlockSkipException.SKIPPED_NO_INPUT);

        BlockResult partial = block.run(input(onlyCode, Set.of("c")), ctx);
        assertThat(partial.metrics().get("llmCalls")).isEqualTo(0);
        assertThat(partial.findings()).isEmpty();
    }

    @Test
    void maxLlmCallsExceededFailsBlock() {
        StyleStampsProperties properties = new StyleStampsProperties();
        properties.setMaxLlmCallsPerRun(1);
        properties.setMaxBatchChars(5);
        StyleStampsCheckBlock limited = blockWith(properties);
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        List<TextBlock> blocks = List.of(para("b1", "aaaaa"), para("b2", "bbbbb"), para("b3", "ccccc"));
        assertThatThrownBy(() -> limited.run(input(blocks, Set.of()), ctx))
                .isInstanceOf(CheckBlockException.class)
                .hasMessageContaining("max LLM calls");
    }

    @Test
    void officeStopwordsIncludedInStampsVariable() {
        DictionarySnapshot stopwords = new DictionarySnapshot(
                DictionaryKind.STOPWORDS,
                UUID.randomUUID(),
                "sw",
                List.of(new DictionaryEntrySnapshot("офисный клише", null, null, null, null, null)));
        OfficeRules rules = new OfficeRules(null, List.of(stopwords), Set.of());
        String formatted = catalog.formatStampsVariable(rules, null);
        assertThat(formatted).contains("офисный клише");
    }

    private BlockContext cancelAfterFirstLlmCall(BlockContext delegate) {
        return new BlockContext() {
            @Override
            public LlmGateway llm() {
                return delegate.llm();
            }

            @Override
            public Clock clock() {
                return delegate.clock();
            }

            @Override
            public boolean cancelled() {
                return llm.recordedCalls().size() >= 1;
            }

            @Override
            public org.slf4j.Logger log() {
                return delegate.log();
            }

            @Override
            public CallContext callContext() {
                return delegate.callContext();
            }
        };
    }

    private static TextBlock para(String id, String text) {
        return new TextBlock(id, "paragraph", text);
    }

    private static CheckInput input(List<TextBlock> blocks, Set<String> changedIds) {
        String plain = blocks.stream().map(TextBlock::text).reduce("", String::concat);
        return new CheckInput(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                blocks,
                changedIds,
                plain,
                null,
                new OfficeRules(null, List.of(), Set.of()),
                null,
                List.of(),
                null,
                null);
    }
}