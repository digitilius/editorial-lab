// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.digitilius.editoriallab.checks.engine.LlmCheckExceptionMapper;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.support.FakeLlmGateway;
import com.digitilius.editoriallab.checks.support.LlmBlockContexts;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.ModelHint;
import com.digitilius.editoriallab.llm.TransientLlmException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class Step410LlmCheckSupportTest {

    private static final String PROMPT = "check.style_stamps";
    private static final CallContext CALL_CTX =
            new CallContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "style.stamps", null, Purpose.CHECK, "corr");

    private final LlmCheckExceptionMapper mapper = new LlmCheckExceptionMapper();
    private final LlmCheckSchemaLoader schemaLoader = new LlmCheckSchemaLoader();
    private final LlmCheckSupport support = new LlmCheckSupport(mapper, schemaLoader);
    private final FakeLlmGateway llm = new FakeLlmGateway();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private BlockContext ctx;

    @BeforeEach
    void setUp() {
        cancelled.set(false);
        ctx = LlmBlockContexts.create(llm, CALL_CTX, cancelled);
    }

    @Test
    void callStructuredUsesModelHintDefault() throws Exception {
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        support.callStructured(ctx, PROMPT, Map.of("k", "v"), StyleStampsLlmOutput.class, "style-stamps");
        assertThat(llm.lastRequest()).isPresent();
        assertThat(llm.lastRequest().orElseThrow().modelHint()).isEqualTo(ModelHint.DEFAULT);
        assertThat(llm.lastRequest().orElseThrow().maxOutputTokens()).isEqualTo(LlmCheckSupport.DEFAULT_MAX_OUTPUT_TOKENS);
        assertThat(llm.lastRequest().orElseThrow().outputSchema()).isNotNull();
    }

    @Test
    void callPassesCallContextFromBlockContext() throws Exception {
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        support.callStructured(ctx, PROMPT, null, StyleStampsLlmOutput.class, "style-stamps");
        assertThat(llm.recordedCalls()).hasSize(1);
        assertThat(llm.recordedCalls().getFirst().callContext()).isEqualTo(CALL_CTX);
    }

    @Test
    void llmExceptionMappedViaMapper() {
        llm.enqueueFailure(PROMPT, new LlmException("connectionNotConfigured", "none"));
        assertThatThrownBy(() -> support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps"))
                .isInstanceOf(CheckBlockException.class)
                .isNotInstanceOf(TransientCheckException.class)
                .hasMessageContaining("connection");
    }

    @Test
    void transientLlmExceptionBecomesTransientCheck() {
        llm.enqueueFailure(PROMPT, new TransientLlmException("transientFailure", "net down"));
        assertThatThrownBy(() -> support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps"))
                .isInstanceOf(TransientCheckException.class);
        llm.enqueueFailure(PROMPT, new LlmException("transientExhausted", "retries"));
        assertThatThrownBy(() -> support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps"))
                .isInstanceOf(TransientCheckException.class);
    }

    @Test
    void cancelledBeforeCallThrows() {
        cancelled.set(true);
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        assertThatThrownBy(() -> support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps"))
                .isInstanceOf(CheckBlockException.class)
                .hasMessage("Check run was cancelled");
        assertThat(llm.recordedCalls()).isEmpty();
    }

    @Test
    void callStructuredForwardsPromptSuffix() throws Exception {
        llm.enqueueSuccess(PROMPT, new StyleStampsLlmOutput(List.of()));
        support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps", "suffix-line");
        assertThat(llm.lastRequest().orElseThrow().promptSuffix()).isEqualTo("suffix-line");
    }

    @Test
    void successfulCallReturnsTypedValue() throws Exception {
        var item = new StyleStampItem("b1", "quote", "expl", null);
        var expected = new StyleStampsLlmOutput(List.of(item));
        llm.enqueueSuccess(PROMPT, expected);
        LlmResult<StyleStampsLlmOutput> result =
                support.callStructured(ctx, PROMPT, Map.of(), StyleStampsLlmOutput.class, "style-stamps");
        assertThat(result.value()).isEqualTo(expected);
        assertThat(result.model()).isEqualTo("fake");
    }
}