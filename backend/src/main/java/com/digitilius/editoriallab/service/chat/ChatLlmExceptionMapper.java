// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.TransientLlmException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component("editlab_ChatLlmExceptionMapper")
public class ChatLlmExceptionMapper {

    static final String QUOTA_DENIED = "quotaDenied";
    static final String TRANSIENT_EXHAUSTED = "transientExhausted";

    public static final String AGENT_ERROR_MESSAGE_RU =
            "Не удалось получить ответ от модели. Попробуйте ещё раз позже.";

    public Optional<ApiException> toSyncStartException(LlmException ex) {
        if (QUOTA_DENIED.equals(ex.getCode())) {
            return Optional.of(new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ErrorCode.QUOTA_EXCEEDED,
                    ex.getMessage() == null ? "Quota denied for model usage" : ex.getMessage()));
        }
        if (ex instanceof TransientLlmException || TRANSIENT_EXHAUSTED.equals(ex.getCode())) {
            return Optional.of(new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ErrorCode.RATE_LIMITED,
                    ex.getMessage() == null ? "Model rate limit exceeded" : ex.getMessage()));
        }
        return Optional.empty();
    }
}