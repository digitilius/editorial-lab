// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Admin process version deployment failure (not an OpenAPI error code).
 */
public class ProcessVersionDeployException extends RuntimeException {

    public enum Code {
        ENGINE_DISABLED,
        VERSION_NOT_FOUND,
        ILLEGAL_STATUS,
        VALIDATION_ERRORS
    }

    private final Code code;

    public ProcessVersionDeployException(Code code) {
        super(code.name());
        this.code = code;
    }

    public ProcessVersionDeployException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
