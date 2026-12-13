// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.error;

public class OperationNotImplementedException extends RuntimeException {

    private final String operationId;

    public OperationNotImplementedException(String operationId) {
        super("Operation not implemented: " + operationId);
        this.operationId = operationId;
    }

    public String getOperationId() {
        return operationId;
    }
}