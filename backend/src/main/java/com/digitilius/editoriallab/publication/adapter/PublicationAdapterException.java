// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.adapter;

/** Adapter failure; {@link #retryable()} drives external-job retries. */
public class PublicationAdapterException extends Exception {

    private final boolean retryable;

    public PublicationAdapterException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public PublicationAdapterException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}