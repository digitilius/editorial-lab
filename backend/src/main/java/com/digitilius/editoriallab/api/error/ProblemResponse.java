// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * RFC 9457 problem details with the contract {@code code} field.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProblemResponse(
        String title,
        int status,
        ErrorCode code,
        String detail,
        String type,
        String instance
) {

    public static ProblemResponse of(ErrorCode code, int status, String title) {
        return new ProblemResponse(title, status, code, null, null, null);
    }

    public static ProblemResponse of(ErrorCode code, int status, String title, String detail) {
        return new ProblemResponse(title, status, code, detail, null, null);
    }
}