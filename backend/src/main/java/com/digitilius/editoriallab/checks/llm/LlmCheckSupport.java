// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.checks.engine.LlmCheckExceptionMapper;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.ModelHint;
import java.util.List;
import java.util.Map;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_LlmCheckSupport")
public final class LlmCheckSupport {

    public static final int DEFAULT_MAX_OUTPUT_TOKENS = 8192;

    private final LlmCheckExceptionMapper mapper;
    private final LlmCheckSchemaLoader schemaLoader;

    public LlmCheckSupport(LlmCheckExceptionMapper mapper, LlmCheckSchemaLoader schemaLoader) {
        this.mapper = mapper;
        this.schemaLoader = schemaLoader;
    }

    public void ensureNotCancelled(BlockContext ctx) throws CheckBlockException {
        if (ctx.cancelled()) {
            throw new CheckBlockException("Check run was cancelled");
        }
    }

    public <T> LlmResult<T> callStructured(
            BlockContext ctx,
            String promptCode,
            Map<String, Object> vars,
            Class<T> outputType,
            String schemaBaseName)
            throws CheckBlockException {
        return callStructured(ctx, promptCode, vars, outputType, schemaBaseName, null);
    }

    public <T> LlmResult<T> callStructured(
            BlockContext ctx,
            String promptCode,
            Map<String, Object> vars,
            Class<T> outputType,
            String schemaBaseName,
            @Nullable String promptSuffix)
            throws CheckBlockException {
        ensureNotCancelled(ctx);
        JsonSchema schema = schemaLoader.load(schemaBaseName);
        Map<String, Object> safeVars = vars == null ? Map.of() : vars;
        LlmRequest<T> req = new LlmRequest<>(
                promptCode,
                safeVars,
                List.of(),
                outputType,
                schema,
                ModelHint.DEFAULT, // TODO(question-3): CHEAP/STRONG mapping not defined yet
                DEFAULT_MAX_OUTPUT_TOKENS,
                promptSuffix);
        try {
            return ctx.llm().call(ctx.callContext(), req);
        } catch (LlmException e) {
            throw mapper.toCheckException(e);
        }
    }
}