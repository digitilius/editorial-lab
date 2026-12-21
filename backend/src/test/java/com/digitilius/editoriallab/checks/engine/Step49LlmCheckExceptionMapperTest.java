// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.InvalidOutputException;
import com.digitilius.editoriallab.checks.exception.QuotaExceededException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.llm.ByokKeyFailedException;
import com.digitilius.editoriallab.llm.ContextTooLongException;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.TransientLlmException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class Step49LlmCheckExceptionMapperTest {

    private final LlmCheckExceptionMapper mapper = new LlmCheckExceptionMapper();

    @ParameterizedTest
    @MethodSource("cases")
    void mapsLlmException(LlmException ex, Class<? extends CheckBlockException> type, String messagePart) {
        CheckBlockException mapped = mapper.toCheckException(ex);
        assertThat(mapped).isInstanceOf(type);
        if (messagePart != null) {
            assertThat(mapped.getMessage()).contains(messagePart);
        }
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                Arguments.of(new TransientLlmException("transientFailure", "net down"), TransientCheckException.class, "net down"),
                Arguments.of(new LlmException("transientExhausted", "retries"), TransientCheckException.class, "retries"),
                Arguments.of(new LlmException("quotaDenied", "limit"), QuotaExceededException.class, "limit"),
                Arguments.of(
                        new com.digitilius.editoriallab.llm.InvalidOutputException("bad json"),
                        InvalidOutputException.class,
                        "bad json"),
                Arguments.of(new ByokKeyFailedException("rejected"), CheckBlockException.class, "BYOK model credentials"),
                Arguments.of(new ContextTooLongException("too big"), CheckBlockException.class, "context limit"),
                Arguments.of(new PromptNotApprovedException("no prompt"), CheckBlockException.class, "not approved"),
                Arguments.of(new LlmException("connectionNotConfigured", "none"), CheckBlockException.class, "connection"),
                Arguments.of(new LlmException("platformKeyFailed", "bad key"), CheckBlockException.class, "Platform model"),
                Arguments.of(new LlmException("promptVarMissing", "x"), CheckBlockException.class, "required variable"),
                Arguments.of(new LlmException("outputSchemaRequired", "schema"), CheckBlockException.class, "schema"),
                Arguments.of(new LlmException("callFailed", "upstream"), CheckBlockException.class, "Model call failed"));
    }

    @Test
    void llmInvalidOutputMapsToChecksInvalidOutputType() {
        var mapped = mapper.toCheckException(new com.digitilius.editoriallab.llm.InvalidOutputException("x"));
        assertThat(mapped).isNotInstanceOf(com.digitilius.editoriallab.llm.InvalidOutputException.class);
        assertThat(mapped).isInstanceOf(InvalidOutputException.class);
    }
}