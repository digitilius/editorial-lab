// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/**
 * Process BPMN version persistence failure (admin UI and tests; not an OpenAPI error code).
 */
public class ProcessVersionException extends RuntimeException {

    public enum Code {
        DEFINITION_NOT_FOUND,
        VERSION_NOT_FOUND,
        BLANK_XML,
        CONCURRENT_VERSION
    }

    private final Code code;

    public ProcessVersionException(Code code) {
        super(code.name());
        this.code = code;
    }

    public ProcessVersionException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
