// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

final class LlmGatewaySupport {

    private LlmGatewaySupport() {}

    static String loggableErrorCode(LlmErrorClassifier.Outcome outcome) {
        return switch (outcome.kind()) {
            case TRANSIENT -> "transientFailure";
            case BYOK_AUTH -> ByokKeyFailedException.CODE;
            case PLATFORM_AUTH -> LlmErrorClassifier.PLATFORM_KEY_FAILED;
            case CONTEXT_TOO_LONG -> ContextTooLongException.CODE;
            case FATAL -> outcome.errorCode() == null ? LlmErrorClassifier.CALL_FAILED : outcome.errorCode();
        };
    }

    static LlmException mapStreamOutcome(LlmErrorClassifier.Outcome outcome, Throwable cause) {
        if (outcome.kind() == LlmErrorClassifier.OutcomeKind.TRANSIENT) {
            return new TransientLlmException("transientFailure", "Transient model failure during stream", cause);
        }
        return errorClassifierToException(outcome, cause);
    }

    private static LlmException errorClassifierToException(LlmErrorClassifier.Outcome outcome, Throwable cause) {
        return switch (outcome.kind()) {
            case BYOK_AUTH -> new ByokKeyFailedException("BYOK credentials were rejected", cause);
            case PLATFORM_AUTH -> new LlmException(
                    LlmErrorClassifier.PLATFORM_KEY_FAILED, "Platform model credentials were rejected", cause);
            case CONTEXT_TOO_LONG -> new ContextTooLongException("Context exceeds the model limit", cause);
            case FATAL -> new LlmException(
                    outcome.errorCode() == null ? LlmErrorClassifier.CALL_FAILED : outcome.errorCode(),
                    "Model stream failed",
                    cause);
            case TRANSIENT -> new TransientLlmException("transientFailure", "Transient model failure", cause);
        };
    }
}