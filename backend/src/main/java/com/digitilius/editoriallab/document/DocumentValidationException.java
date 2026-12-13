// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import java.util.List;

/**
 * Raised when a document JSON fails structural checks, schema version rules, closed node/mark lists,
 * or JSON Schema validation.
 */
public class DocumentValidationException extends RuntimeException {

    private final DocumentErrorCode code;
    private final List<DocumentValidationDetail> details;

    public DocumentValidationException(
            DocumentErrorCode code, String message, List<DocumentValidationDetail> details) {
        super(message);
        this.code = code;
        this.details = List.copyOf(details);
    }

    public DocumentValidationException(DocumentErrorCode code, String message) {
        this(code, message, List.of());
    }

    public DocumentErrorCode getCode() {
        return code;
    }

    public List<DocumentValidationDetail> getDetails() {
        return details;
    }
}