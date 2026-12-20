// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** No approved prompt version is available for the requested code and office. */
public class PromptNotApprovedException extends LlmException {

    public static final String CODE = "promptNotApproved";

    public PromptNotApprovedException(String message) {
        super(CODE, message);
    }
}