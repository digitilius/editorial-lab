// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.exception.InvalidOutputException;
import com.digitilius.editoriallab.checks.exception.QuotaExceededException;
import com.digitilius.editoriallab.checks.exception.TransientCheckException;
import com.digitilius.editoriallab.llm.ByokKeyFailedException;
import com.digitilius.editoriallab.llm.ContextTooLongException;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.TransientLlmException;
import org.springframework.stereotype.Component;

@Component("editlab_LlmCheckExceptionMapper")
public final class LlmCheckExceptionMapper {

    // Package-private constants on source types; literals kept here for mapping.
    private static final String QUOTA_DENIED = "quotaDenied"; // DefaultLlmGateway.QUOTA_DENIED
    private static final String TRANSIENT_EXHAUSTED = "transientExhausted"; // DefaultLlmGateway.TRANSIENT_EXHAUSTED
    private static final String CONNECTION_NOT_CONFIGURED = "connectionNotConfigured"; // DefaultConnectionResolver
    private static final String PLATFORM_KEY_FAILED = "platformKeyFailed"; // LlmErrorClassifier
    private static final String CALL_FAILED = "callFailed"; // LlmErrorClassifier
    private static final String PROMPT_VAR_MISSING = "promptVarMissing"; // PromptTemplateRenderer
    private static final String OUTPUT_SCHEMA_REQUIRED = "outputSchemaRequired"; // DefaultLlmGateway

    public CheckBlockException toCheckException(LlmException ex) {
        if (ex instanceof TransientLlmException) {
            return transientFrom(ex);
        }
        if (ex instanceof com.digitilius.editoriallab.llm.InvalidOutputException invalidOutput) {
            return new InvalidOutputException(
                    invalidOutput.getMessage() == null ? "Invalid model output" : invalidOutput.getMessage(),
                    invalidOutput);
        }
        if (ex instanceof ByokKeyFailedException byok) {
            return new CheckBlockException(withDetail("BYOK model credentials were rejected", byok), byok);
        }
        if (ex instanceof ContextTooLongException tooLong) {
            return new CheckBlockException(withDetail("Request exceeds the model context limit", tooLong), tooLong);
        }
        if (ex instanceof PromptNotApprovedException notApproved) {
            return new CheckBlockException(withDetail("Prompt is not approved for this office", notApproved), notApproved);
        }

        String code = ex.getCode();
        if (TRANSIENT_EXHAUSTED.equals(code)) {
            return transientFrom(ex);
        }
        if (QUOTA_DENIED.equals(code)) {
            return new QuotaExceededException(ex.getMessage() == null ? "Quota denied for model usage" : ex.getMessage());
        }
        return switch (code) {
            case CONNECTION_NOT_CONFIGURED ->
                    new CheckBlockException(withDetail("No model connection is configured for this office", ex), ex);
            case PLATFORM_KEY_FAILED ->
                    new CheckBlockException(withDetail("Platform model credentials were rejected", ex), ex);
            case ByokKeyFailedException.CODE ->
                    new CheckBlockException(withDetail("BYOK model credentials were rejected", ex), ex);
            case ContextTooLongException.CODE ->
                    new CheckBlockException(withDetail("Request exceeds the model context limit", ex), ex);
            case PROMPT_VAR_MISSING ->
                    new CheckBlockException(withDetail("Prompt template is missing a required variable", ex), ex);
            case OUTPUT_SCHEMA_REQUIRED ->
                    new CheckBlockException(withDetail("Structured output requires a schema", ex), ex);
            case CALL_FAILED ->
                    new CheckBlockException(withDetail("Model call failed", ex), ex);
            default ->
                    new CheckBlockException(
                            ex.getMessage() == null || ex.getMessage().isBlank()
                                    ? "Model call failed"
                                    : ex.getMessage(),
                            ex);
        };
    }

    private static TransientCheckException transientFrom(LlmException ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = "Transient model failure";
        }
        return new TransientCheckException(message, ex);
    }

    private static String withDetail(String prefix, LlmException ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return prefix;
        }
        return prefix + ": " + msg;
    }
}