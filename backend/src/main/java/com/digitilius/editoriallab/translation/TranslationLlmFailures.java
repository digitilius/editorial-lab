// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.llm.InvalidOutputException;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.TransientLlmException;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import com.digitilius.editoriallab.sources.url.UrlFetchFailureReason;

/** Maps translation worker LLM and URL failures to retry vs permanent job failure. */
public final class TranslationLlmFailures {

    private TranslationLlmFailures() {}

    public static boolean isRetryableUrlFailure(UrlFetchFailureReason reason) {
        return switch (reason) {
            case TIMEOUT, DNS_FAILED, IO_ERROR, HTTP_ERROR -> true;
            default -> false;
        };
    }

    public static void throwIfPermanentLlm(LlmException ex) throws Exception {
        if (ex instanceof PromptNotApprovedException) {
            throw new ExternalJobPermanentFailureException(ex.getMessage(), ex);
        }
        if (ex instanceof TransientLlmException || ex instanceof InvalidOutputException) {
            throw ex;
        }
        if ("quotaDenied".equals(ex.getCode())) {
            throw new ExternalJobPermanentFailureException(ex.getMessage(), ex);
        }
        throw ex;
    }
}